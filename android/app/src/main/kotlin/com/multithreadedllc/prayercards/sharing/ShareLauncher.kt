package com.multithreadedllc.prayercards.sharing

import com.multithreadedllc.prayercards.prayerkit.cards.CardListItem
import com.multithreadedllc.prayercards.prayerkit.cards.listedCard
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayers.ChangeFailure
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A share that is ready for the share sheet. */
sealed interface PendingShare {
    val title: String

    data class Text(override val title: String, val text: String) : PendingShare

    data class File(override val title: String, val file: java.io.File) : PendingShare
}

/** A screen's share that waits for the sheet, or why there is none. */
data class ShareState(val pending: PendingShare? = null, val failure: ChangeFailure? = null)

/** The Share button of a page. A [failure] says why its share cannot be built. */
data class ShareButton(
    val isShown: Boolean = false,
    val isEnabled: Boolean = false,
    val failure: ChangeFailure? = null,
)

/**
 * The one way to a share. A tap reads the stored record and its protection again, because either may
 * have changed since the screen was read, and a protected card must send nothing.
 */
class ShareLauncher(
    private val readPrayers: () -> List<PrayerListItem>,
    private val readCard: (Long) -> CardListItem?,
    private val readCardPrayers: (Long) -> List<PrayerListItem>,
    private val isShareable: (Long) -> Boolean,
    private val directory: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val buildPrayer: (PrayerRequestRecord) -> ShareItem = ShareItemBuilder::prayer,
    private val buildCard: (PrayerCardRecord, List<PrayerRequestRecord>) -> ShareItem? = ShareItemBuilder::card,
) {
    constructor(database: () -> PrayerDatabase, cacheDirectory: File) : this(
        readPrayers = {
            PrayerStore(database()).prayers(PrayerSegment.All, isSessionUnlocked = false, includesArchived = true)
        },
        readCard = { database().listedCard(it, isSessionUnlocked = false) },
        readCardPrayers = { PrayerStore(database()).prayers(it) },
        isShareable = { ShareItemBuilder.isShareable(it, database()) },
        // The folder that res/xml/prayercard_paths.xml serves.
        directory = cacheDirectory.resolve("prayercards"),
    )

    /** Null when there is nothing to send. Throws when the share cannot be built or its file written. */
    suspend fun prayer(id: Long): PendingShare? = withContext(dispatcher) {
        readPrayers().firstOrNull { it.record.id == id }
            ?.takeIf { isShareable(it.record.prayerCardId) }
            ?.let { pending(buildPrayer(it.record)) }
    }

    /** As [prayer]. The system card is not shared as a card. */
    suspend fun card(id: Long): PendingShare? = withContext(dispatcher) {
        val item = readCard(id)?.takeUnless { it.isMasked || it.card.isSystem == true }
        if (item == null || !isShareable(id)) return@withContext null
        buildCard(item.card, readCardPrayers(id).map { it.record })?.let(::pending)
    }

    /**
     * Those of [cardIds] whose prayers offer Share. A card whose protection cannot be read is left
     * out. Blocks.
     */
    fun shareableCardIds(cardIds: Iterable<Long>): Set<Long> = cardIds.toSet().filterTo(mutableSetOf(), ::offersShare)

    /** The button of a prayer's page. Blocks. */
    fun prayerButton(prayer: PrayerRequestRecord): ShareButton =
        if (offersShare(prayer.prayerCardId)) button { buildPrayer(prayer) } else ShareButton()

    /** The button of a card's page. Blocks. */
    fun cardButton(card: PrayerCardRecord, isProtected: Boolean, prayers: List<PrayerRequestRecord>): ShareButton =
        if (card.isSystem == true || isProtected) ShareButton() else button { buildCard(card, prayers) }

    private fun offersShare(cardId: Long) = try {
        isShareable(cardId)
    } catch (_: Exception) {
        false
    }

    private fun button(build: () -> ShareItem?) = try {
        ShareButton(isShown = true, isEnabled = build() != null)
    } catch (error: Exception) {
        ShareButton(isShown = true, failure = ChangeFailure(error.localizedMessage))
    }

    private fun pending(item: ShareItem): PendingShare = when (val content = item.content) {
        is ShareItem.Content.Text -> PendingShare.Text(item.title, content.text)
        is ShareItem.Content.File -> PendingShare.File(item.title, content.file.write(directory))
    }
}

/** A view model's taps on Share, which keep what they reach in the screen's state. */
internal class ShareRequests(
    private val launcher: ShareLauncher,
    private val scope: CoroutineScope,
    private val shown: () -> ShareState,
    private val show: (ShareState) -> Unit,
    private val nothingToSend: () -> Unit,
) {
    private var job: Job? = null

    fun prayer(id: Long) = start { launcher.prayer(id) }

    fun card(id: Long) = start { launcher.card(id) }

    fun opened() = show(shown().copy(pending = null))

    fun failureShown() = show(shown().copy(failure = null))

    private fun start(read: suspend () -> PendingShare?) {
        // One sheet at a time, however often Share is tapped before it opens.
        if (job?.isActive == true || shown().pending != null) return
        job = scope.launch {
            try {
                val share = read()
                if (share == null) nothingToSend() else show(shown().copy(pending = share))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                show(shown().copy(failure = ChangeFailure(error.localizedMessage)))
            }
        }
    }
}
