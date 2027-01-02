package com.multithreadedllc.prayercards.sharing

import com.multithreadedllc.prayercards.prayerkit.sharing.ShareCodec
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareEncoding
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private val shareDirectory = File("../../contracts/share")

private fun fixtureLink(name: String): String = shareDirectory.resolve(name).readText().trim()

private fun fileLink(file: File): String = file.absoluteFile.toURI().toString()

private fun readFromDisk(link: String): ByteArray =
    File(URI(link)).inputStream().use(InboundShareHandler::readCapped)

/** The cases of the iOS InboundShareHandlerTests, then those of Android's own route and order. */
class InboundShareHandlerTests {
    private val scope = CoroutineScope(SupervisorJob())

    @After
    fun cancelReads() = scope.cancel()

    private fun handler(readLimit: Duration = 10.seconds, readFile: (String) -> ByteArray = ::readFromDisk) =
        InboundShareHandler(scope, readLimit = readLimit, readFile = readFile)

    private fun InboundShareHandler.receive(
        link: String,
        mimeType: String? = null,
        fileName: String? = null,
    ) = runBlocking { handle(link, mimeType) { fileName }.join() }

    private fun head(handler: InboundShareHandler) = handler.queue.value.firstOrNull()?.content

    private fun payload(handler: InboundShareHandler) =
        (head(handler) as? InboundShareHandler.Content.Payload)?.payload

    private fun failed(failure: InboundShareHandler.Failure) = InboundShareHandler.Content.Failed(failure)

    @Test
    fun requestLinkQueuesPayload() {
        val handler = handler()
        handler.receive(fixtureLink("request.url"))

        val expected = SharePayload.Request(
            SharedPrayer("Heal my friend's knee", "Surgery next week; pray for \"steady hands\""),
        )
        assertEquals(expected, payload(handler))
        assertTrue(handler.isDeepLinkSession.value)
    }

    @Test
    fun cardLinkQueuesCard() {
        val handler = handler()
        handler.receive(fixtureLink("card.url"))

        assertTrue("${head(handler)}", payload(handler) is SharePayload.Card)
    }

    @Test
    fun legacyQueryLink() {
        val handler = handler()
        handler.receive(fixtureLink("legacy-request.url"))

        assertTrue("${head(handler)}", payload(handler) != null)
    }

    @Test
    fun prayercardFile() {
        val handler = handler()
        handler.receive(fileLink(shareDirectory.resolve("oversize.prayercard")))

        assertTrue("${head(handler)}", payload(handler) is SharePayload.Card)
        assertFalse(handler.isDeepLinkSession.value)
    }

    @Test
    fun corruptFile() {
        val handler = handler { "not gzip".encodeToByteArray() }
        handler.receive("file:///tmp/bad.prayercard")

        assertEquals(failed(InboundShareHandler.Failure.InvalidFile), head(handler))
    }

    @Test
    fun emptyFile() {
        val handler = handler { ByteArray(0) }
        handler.receive("file:///tmp/empty.prayercard")

        assertEquals(failed(InboundShareHandler.Failure.InvalidFile), head(handler))
    }

    @Test
    fun unreadableFile() {
        val handler = handler { throw IOException("locked") }
        handler.receive("file:///tmp/locked.prayercard")

        assertEquals(failed(InboundShareHandler.Failure.InvalidFile), head(handler))
    }

    @Test
    fun invalidRequestLink() {
        val handler = handler()
        handler.receive("https://practicingprayerapp.com/share/r?v=2&d=z.AAAA")

        assertEquals(failed(InboundShareHandler.Failure.InvalidRequestLink), head(handler))
        assertTrue(handler.isDeepLinkSession.value)
    }

    @Test
    fun invalidCardLink() {
        val handler = handler()
        handler.receive("https://practicingprayerapp.com/share/c?v=2&d=z.AAAA")

        assertEquals(failed(InboundShareHandler.Failure.InvalidCardLink), head(handler))
    }

    @Test
    fun newerVersionLink() {
        val handler = handler()
        handler.receive(fixtureLink("v3.url"))

        assertEquals(failed(InboundShareHandler.Failure.NewerVersion), head(handler))
    }

    @Test
    fun emptyPayload() {
        val encoding = ShareCodec.encode(SharePayload.Request(SharedPrayer(" ", null)))
        val handler = handler()
        handler.receive((encoding as ShareEncoding.Link).url)

        assertEquals(emptyList<InboundShareHandler.Item>(), handler.queue.value)
    }

    @Test
    fun foreignLink() {
        val handler = handler()
        handler.receive("https://example.com/share/r?title=x")

        assertEquals(emptyList<InboundShareHandler.Item>(), handler.queue.value)
        assertFalse(handler.isDeepLinkSession.value)
    }

    @Test
    fun browsingActivity() {
        val handler = handler()
        // The data of a `VIEW` intent, as `Intent.getDataString` gives it.
        handler.receive(fixtureLink("request.url"))

        assertEquals(1, handler.queue.value.size)
    }

    @Test
    fun queueIsFifo() {
        val handler = handler()
        handler.receive(fixtureLink("request.url"))
        handler.receive(fixtureLink("card.url"))

        assertEquals(2, handler.queue.value.size)
        handler.dismissHead()
        assertTrue("${head(handler)}", payload(handler) is SharePayload.Card)
    }

    @Test
    fun `The same link delivered twice queues one item until it is dismissed`() {
        val handler = handler()
        val link = fixtureLink("request.url")
        handler.receive(link)
        handler.receive(link)
        assertEquals(1, handler.queue.value.size)

        handler.dismissHead()
        handler.receive(link)
        assertEquals(1, handler.queue.value.size)
    }

    @Test
    fun fileOverTheCapIsRejectedWithoutReadingItAll() {
        var taken = 0
        val endless = object : InputStream() {
            override fun read(): Int = 0.also { taken++ }

            override fun read(b: ByteArray, off: Int, len: Int): Int = len.also { taken += len }
        }

        assertThrows(IOException::class.java) { InboundShareHandler.readCapped(endless) }

        assertEquals(ShareCodec.maxFileBytes + 1, taken)
        assertThrows(IOException::class.java) {
            InboundShareHandler.readCapped(ByteArrayInputStream(ByteArray(ShareCodec.maxFileBytes + 1)))
        }
        val largest = ByteArray(ShareCodec.maxFileBytes)
        assertEquals(largest.size, InboundShareHandler.readCapped(ByteArrayInputStream(largest)).size)
        assertTrue(readFromDisk(fileLink(shareDirectory.resolve("oversize.prayercard"))).size <= largest.size)
    }

    @Test
    fun suggestedTitleTravelsWithThePayload() {
        val handler = handler()
        handler.enqueue(SharePayload.Card("Imported May 3", emptyList()), cardTitle = "Imported May 3")

        assertEquals("Imported May 3", handler.queue.value.first().cardTitle)
    }

    @Test
    fun aTextQueuesWithItsCardTitleAndMarksNoDeepLinkSession() {
        val release = CountDownLatch(1)
        val handler = handler()
        val content = InboundShareHandler.Content.Payload(SharePayload.Card("Imported May 3", emptyList()))

        val job = handler.handleText {
            release.await(10, TimeUnit.SECONDS)
            content
        }

        assertEquals(1, handler.pendingReads.value)
        assertFalse(handler.isIdle)
        release.countDown()
        runBlocking { job.join() }
        assertEquals(0, handler.pendingReads.value)
        assertEquals(content, head(handler))
        assertEquals("Imported May 3", handler.queue.value.single().cardTitle)
        assertFalse(handler.isDeepLinkSession.value)
    }

    @Test
    fun theSameTextOrErrorTwiceQueuesOneItem() {
        val handler = handler()
        val content = InboundShareHandler.Content.Payload(SharePayload.Card("Imported May 3", emptyList()))

        runBlocking {
            handler.handleText { content }.join()
            handler.handleText { content }.join()
        }
        assertEquals(1, handler.queue.value.size)

        handler.enqueue(InboundShareHandler.Failure.EmptyText)
        handler.enqueue(InboundShareHandler.Failure.EmptyText)

        assertEquals(2, handler.queue.value.size)
        handler.dismissHead()
        assertEquals(failed(InboundShareHandler.Failure.EmptyText), head(handler))
    }

    @Test
    fun everyLinkAndFileThatAnAppSharesQueuesAPayload() {
        val names = shareDirectory.list().orEmpty()
            .filter { (it.endsWith(".url") && it != "v3.url") || it.endsWith(".prayercard") }
        assertTrue("$names", names.size >= 10)

        for (name in names) {
            val handler = handler()
            val file = shareDirectory.resolve(name)
            handler.receive(if (name.endsWith(".url")) fixtureLink(name) else fileLink(file))

            assertTrue("$name gave ${head(handler)}", payload(handler) != null)
        }
    }

    @Test
    fun aContentLinkOfThePrayerCardTypeIsAFileWhateverItsName() {
        val card = shareDirectory.resolve("oversize.prayercard").readBytes()
        val typed = handler { card }
        typed.receive("content://mail/attachment/7", mimeType = "application/x-prayercard", fileName = "noname")
        val named = handler { card }
        named.receive("content://mail/attachment/7", mimeType = "application/octet-stream", fileName = "a.prayercard")
        val other = handler { card }
        other.receive("content://mail/attachment/7", mimeType = "application/octet-stream", fileName = "a.txt")

        assertTrue("${head(typed)}", payload(typed) is SharePayload.Card)
        assertTrue("${head(named)}", payload(named) is SharePayload.Card)
        assertEquals(emptyList<InboundShareHandler.Item>(), other.queue.value)
    }

    @Test
    fun aLinkNeverPassesAFileThatIsStillBeingRead() {
        val release = CountDownLatch(1)
        val card = shareDirectory.resolve("oversize.prayercard").readBytes()
        val handler = handler {
            release.await(10, TimeUnit.SECONDS)
            card
        }

        val file = handler.handle("file:///tmp/slow.prayercard")
        val link = handler.handle(fixtureLink("request.url"))

        // The share link is marked as it arrives, ahead of the read before it.
        assertTrue(handler.isDeepLinkSession.value)
        assertEquals(2, handler.pendingReads.value)
        assertFalse(handler.isIdle)
        assertEquals(emptyList<InboundShareHandler.Item>(), handler.queue.value)

        release.countDown()
        runBlocking {
            file.join()
            link.join()
        }

        assertEquals(0, handler.pendingReads.value)
        assertTrue("${head(handler)}", payload(handler) is SharePayload.Card)
        handler.dismissHead()
        assertTrue("${head(handler)}", payload(handler) is SharePayload.Request)
        handler.dismissHead()
        assertTrue(handler.isIdle)
    }

    @Test
    fun aFileReadThatDoesNotAnswerIsAnInvalidFileAndLaterItemsFollow() {
        val release = CountDownLatch(1)
        val readers = ConcurrentLinkedQueue<Thread>()
        val card = shareDirectory.resolve("oversize.prayercard").readBytes()
        val handler = handler(readLimit = 500.milliseconds) {
            readers += Thread.currentThread()
            release.await(10, TimeUnit.SECONDS)
            card
        }

        val jobs = listOf(
            handler.handle("file:///tmp/hung.prayercard"),
            handler.handle("file:///tmp/also-hung.prayercard"),
            handler.handle(fixtureLink("request.url")),
        )
        runBlocking { jobs.joinAll() }

        assertEquals(2, readers.count { it.isAlive })
        assertEquals(0, handler.pendingReads.value)

        release.countDown()
        readers.forEach { it.join() }

        assertEquals(2, handler.queue.value.size)
        assertEquals(failed(InboundShareHandler.Failure.InvalidFile), head(handler))
        handler.dismissHead()
        assertTrue("${head(handler)}", payload(handler) is SharePayload.Request)
    }

    @Test
    fun aNameQueryThatDoesNotAnswerIsAnInvalidFileAndALaterLinkFollows() {
        val release = CountDownLatch(1)
        val queries = ConcurrentLinkedQueue<Thread>()
        val card = shareDirectory.resolve("oversize.prayercard").readBytes()
        val handler = handler(readLimit = 500.milliseconds) { card }

        val file = handler.handle("content://mail/attachment/7", "application/octet-stream") {
            queries += Thread.currentThread()
            release.await(10, TimeUnit.SECONDS)
            "a.prayercard"
        }
        val link = handler.handle(fixtureLink("request.url"))
        runBlocking { joinAll(file, link) }

        assertEquals(1, queries.count { it.isAlive })
        assertEquals(0, handler.pendingReads.value)

        release.countDown()
        queries.forEach { it.join() }

        assertEquals(2, handler.queue.value.size)
        assertEquals(failed(InboundShareHandler.Failure.InvalidFile), head(handler))
        handler.dismissHead()
        assertTrue("${head(handler)}", payload(handler) is SharePayload.Request)
    }
}
