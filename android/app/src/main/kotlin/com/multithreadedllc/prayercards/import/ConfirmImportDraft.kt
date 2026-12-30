package com.multithreadedllc.prayercards.`import`

import android.text.format.DateFormat
import android.util.Log
import com.multithreadedllc.prayercards.prayerkit.`import`.ImportResolver
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.TextNormalization
import com.multithreadedllc.prayercards.prayerkit.sharing.isUnicodeWhitespace
import com.multithreadedllc.prayercards.prayers.KeptQuickAdd
import com.multithreadedllc.prayercards.prayers.QuickAddDraftStore
import com.multithreadedllc.prayercards.prayers.QuickAddText
import com.multithreadedllc.prayercards.prayers.QuickAddTo
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A Confirm Import screen's text, which is too large for the saved instance state. */
@Serializable
data class ConfirmImportDraft(val id: String, val form: KeptQuickAdd)

private const val FILE_NAME = "confirm-import-draft.json"

private fun monthAndDay(): DateTimeFormatter {
    val locale = Locale.getDefault()
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMd"), locale)
}

/**
 * The one draft of Confirm Import, in a file of [folder]. A new one takes the place of the one before it,
 * whose screen can then neither read, write nor delete it. [formatter] writes the month and day of a
 * default Card Title.
 */
class ConfirmImportDrafts(
    private val folder: () -> File,
    private val scope: CoroutineScope,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> LocalDateTime = LocalDateTime::now,
    private val formatter: () -> DateTimeFormatter = ::monthAndDay,
) {
    // One at a time and in order, so that an older write never lands on a newer one or after a delete.
    private val dispatcher = ioDispatcher.limitedParallelism(1)

    private val waiting = AtomicReference<ConfirmImportDraft?>(null)

    @Volatile
    private var currentId: String? = null

    fun dateFormatter(): DateTimeFormatter = formatter()

    /**
     * Writes a draft of [payload] and returns its ID. Card Title starts with [cardTitle], else with the
     * shared title. Throws [IOException] when the file cannot be written.
     */
    suspend fun create(payload: SharePayload, cardTitle: String? = null): String = withContext(dispatcher) {
        val (sharedTitle, prayers) = when (payload) {
            is SharePayload.Request -> payload.prayer.title to listOf(payload.prayer)
            is SharePayload.Card -> payload.title to payload.requests
        }
        val title = cardTitle
            ?: TextNormalization.normalizeQuotes(sharedTitle).takeUnless { it.all(Char::isUnicodeWhitespace) }
            ?: ImportResolver.defaultCardTitle(now(), formatter())
        val entries = prayers.mapIndexed { index, prayer ->
            QuickAddText(index, prayer.title, prayer.notes.orEmpty())
        }
        val draft = ConfirmImportDraft(
            id = UUID.randomUUID().toString(),
            form = KeptQuickAdd(
                addTo = QuickAddTo.NewCard,
                cardTitle = title,
                collectionId = 0,
                pickedCardId = null,
                entries = entries,
                nextId = entries.size,
                startingEntries = entries,
                startingCardTitle = title,
            ),
        )
        currentId = draft.id
        write(draft)
        draft.id
    }

    /** Null when the draft [id] is gone, replaced or unreadable. */
    suspend fun read(id: String): ConfirmImportDraft? = withContext(dispatcher) {
        val draft = try {
            Json.decodeFromString<ConfirmImportDraft>(file().readText())
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        draft?.takeIf { it.id == id }?.also { currentId = id }
    }

    /** Writes [draft] later, and only the newest of those that wait. It returns at once. */
    fun keep(draft: ConfirmImportDraft) {
        if (draft.id != currentId) return
        waiting.set(draft)
        scope.launch(dispatcher) {
            val newest = waiting.getAndSet(null) ?: return@launch
            if (newest.id != currentId) return@launch
            try {
                write(newest)
            } catch (error: IOException) {
                Log.w("ConfirmImportDrafts", "Could not write the draft: ${error.javaClass.simpleName}")
            }
        }
    }

    /** Deletes the draft [id], after which no write of it lands. */
    fun close(id: String): Job = scope.launch(dispatcher) {
        if (id != currentId) return@launch
        currentId = null
        file().delete()
        temporaryFile().delete()
    }

    /** The form's store for [draft], which [read] has returned. */
    fun formStore(draft: ConfirmImportDraft): QuickAddDraftStore = object : QuickAddDraftStore {
        private var kept = draft.form

        override fun read(): KeptQuickAdd = kept

        override fun write(kept: KeptQuickAdd) {
            this.kept = kept
            keep(draft.copy(form = kept))
        }
    }

    private fun file() = File(folder(), FILE_NAME)

    private fun temporaryFile() = File(folder(), "$FILE_NAME.new")

    // A rename replaces the file in one step, so a process that dies while writing leaves the last draft.
    private fun write(draft: ConfirmImportDraft) {
        val temporary = temporaryFile()
        temporary.writeText(Json.encodeToString(draft))
        if (!temporary.renameTo(file())) throw IOException("The draft file could not be replaced")
    }
}
