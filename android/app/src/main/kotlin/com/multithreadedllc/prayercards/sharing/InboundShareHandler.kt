package com.multithreadedllc.prayercards.sharing

import com.multithreadedllc.prayercards.prayerkit.sharing.InboundShareRoute
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareCodec
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareDecodeResult
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val PRAYER_CARD_TYPE = "application/x-prayercard"

/**
 * Receives the share links, `.prayercard` files and text that the system hands the app and queues each as a
 * payload to confirm or a failure to report. [readFile] blocks and throws for a file it cannot read.
 */
class InboundShareHandler(
    private val scope: CoroutineScope,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val readFile: (link: String) -> ByteArray,
) {
    enum class Failure { InvalidRequestLink, InvalidCardLink, InvalidFile, NewerVersion, EmptyText, PayloadTooLarge }

    sealed interface Content {
        data class Payload(val payload: SharePayload) : Content

        data class Failed(val failure: Failure) : Content
    }

    data class Item(
        val id: UUID,
        val content: Content,
        /** A parsed title proposed for the new card; null for links and files. */
        val cardTitle: String? = null,
    )

    // One at a time and in order, so that a link never passes a file that is still being read.
    private val serial = ioDispatcher.limitedParallelism(1)

    // Apart from the reads, because parsing a large text is work for the processor. In order too.
    private val parsing = Dispatchers.Default.limitedParallelism(1)

    private val mutableQueue = MutableStateFlow<List<Item>>(emptyList())
    val queue: StateFlow<List<Item>> = mutableQueue.asStateFlow()

    private val mutableIsDeepLinkSession = MutableStateFlow(false)

    /** Set once a share link opens the app, so the first-run welcome and tour never cover the import. */
    val isDeepLinkSession: StateFlow<Boolean> = mutableIsDeepLinkSession.asStateFlow()

    private val mutablePendingReads = MutableStateFlow(0)

    /** The links, files and texts that have arrived and are not yet in the queue or ignored. */
    val pendingReads: StateFlow<Int> = mutablePendingReads.asStateFlow()

    /** Whether nothing waits and nothing is being read. */
    // The reads first, because one is counted out only after its item is in the queue.
    val isIdle: Boolean get() = pendingReads.value == 0 && queue.value.isEmpty()

    /**
     * Takes [link], with the type of the intent that carried it. It is read and decoded later, in the order
     * of the calls. [fileName] blocks, and is what the app that holds a file calls it.
     */
    fun handle(link: String, mimeType: String? = null, fileName: () -> String? = { null }): Job {
        // Marked as it arrives, readable or not.
        if (InboundShareRoute(link) is InboundShareRoute.Link) mutableIsDeepLinkSession.value = true
        return pending(serial) { read(link, mimeType, fileName) }
    }

    /**
     * Takes text that another app selected or shared. [parse] runs later, off the main thread and in the
     * order of the calls. It never marks a deep link session.
     */
    fun handleText(parse: () -> Content): Job = pending(parsing) {
        when (val content = parse()) {
            is Content.Payload -> enqueue(content.payload, (content.payload as? SharePayload.Card)?.title)
            is Content.Failed -> enqueue(content.failure)
        }
    }

    fun enqueue(payload: SharePayload, cardTitle: String? = null) = add(Content.Payload(payload), cardTitle)

    fun enqueue(failure: Failure) = add(Content.Failed(failure))

    fun dismissHead() = mutableQueue.update { it.drop(1) }

    // Counted from the call, so that nothing else takes the screen before the item is in the queue.
    private fun pending(dispatcher: CoroutineDispatcher, work: () -> Unit): Job {
        mutablePendingReads.update { it + 1 }
        return scope.launch(dispatcher) {
            try {
                work()
            } finally {
                mutablePendingReads.update { it - 1 }
            }
        }
    }

    private fun read(link: String, mimeType: String?, fileName: () -> String?) {
        when (val route = route(link, mimeType, fileName)) {
            is InboundShareRoute.Link -> receive(
                ShareCodec.decode(link),
                invalid = when (route.kind) {
                    InboundShareRoute.LinkKind.Request -> Failure.InvalidRequestLink
                    InboundShareRoute.LinkKind.Card -> Failure.InvalidCardLink
                },
            )
            InboundShareRoute.File -> {
                val data = try {
                    readFile(link)
                } catch (_: Exception) {
                    add(Content.Failed(Failure.InvalidFile))
                    return
                }
                receive(ShareCodec.decode(data), invalid = Failure.InvalidFile)
            }
            InboundShareRoute.Ignored -> Unit
        }
    }

    private fun route(link: String, mimeType: String?, fileName: () -> String?): InboundShareRoute {
        // A `content` link of this type is a file whatever the app that holds it calls it.
        if (mimeType == PRAYER_CARD_TYPE && link.startsWith("content:", ignoreCase = true)) {
            return InboundShareRoute.File
        }
        val name = try {
            fileName()
        } catch (_: Exception) {
            null
        }
        return InboundShareRoute(link, name)
    }

    private fun receive(result: ShareDecodeResult, invalid: Failure) {
        when (result) {
            is ShareDecodeResult.Payload -> enqueue(result.payload)
            ShareDecodeResult.NewerVersion -> add(Content.Failed(Failure.NewerVersion))
            ShareDecodeResult.Invalid -> add(Content.Failed(invalid))
            ShareDecodeResult.Empty, ShareDecodeResult.NotAShareLink -> Unit
        }
    }

    // One link can be delivered twice in a row, which must not ask the person twice.
    private fun add(content: Content, cardTitle: String? = null) = mutableQueue.update {
        if (it.lastOrNull()?.content == content) it else it + Item(UUID.randomUUID(), content, cardTitle)
    }

    companion object {
        /** Reads at most `ShareCodec.maxFileBytes` and one byte, so that a hostile file never loads whole. */
        fun readCapped(stream: InputStream): ByteArray {
            val buffer = ByteArray(ShareCodec.maxFileBytes + 1)
            var count = 0
            while (count < buffer.size) {
                val read = stream.read(buffer, count, buffer.size - count)
                if (read < 0) break
                count += read
            }
            if (count > ShareCodec.maxFileBytes) throw IOException("The file is too large")
            return buffer.copyOf(count)
        }
    }
}
