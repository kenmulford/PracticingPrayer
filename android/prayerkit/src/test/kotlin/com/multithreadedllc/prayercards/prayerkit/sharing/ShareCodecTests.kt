package com.multithreadedllc.prayercards.prayerkit.sharing

import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.Deflater
import kotlin.random.Random
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

// Gradle runs a module's tests from the module's directory.
private fun contractShare(file: String) = File("../../contracts/share", file)

private const val SHARE_BASE = "https://practicingprayerapp.com/share"
private const val FIXTURE_VARIABLE = "PP_WRITE_SHARE_FIXTURES"

private fun expectedResult(stem: String): ShareDecodeResult {
    val root = Json.parseToJsonElement(contractShare("$stem.expected.json").readText()).jsonObject
    fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull
    if (root.text("result") == "newerVersion") return ShareDecodeResult.NewerVersion
    val prayers = root.getValue("requests").jsonArray.map {
        SharedPrayer(title = it.jsonObject.text("title")!!, notes = it.jsonObject.text("notes"))
    }
    val payload = if (root.text("kind") == "request") {
        SharePayload.Request(prayers[0])
    } else {
        SharePayload.Card(root.text("title")!!, prayers)
    }
    return ShareDecodeResult.Payload(payload)
}

private val swiftRequest = SharedPrayer("Safe travel for Anna\u2019s trip", "Flight lands \u201CFriday\u201D")
private const val SWIFT_CARD_TITLE = "Church family"
private val swiftCardRequests = listOf(
    SharedPrayer("Pastor\u2019s sabbatical", null),
    SharedPrayer("New roof", "Estimate due \u201Csoon\u201D"),
)

private fun gzipped(json: String): ByteArray = Gzip.compress(json.encodeToByteArray())

private fun rawDeflate(data: ByteArray): ByteArray {
    val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
    try {
        deflater.setInput(data)
        deflater.finish()
        val output = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (!deflater.finished()) {
            output.write(chunk, 0, deflater.deflate(chunk))
        }
        return output.toByteArray()
    } finally {
        deflater.end()
    }
}

private fun link(path: String, payload: ByteArray, prefix: String = "z."): String =
    "$SHARE_BASE/$path?v=2&d=$prefix${ShareCodec.base64URL(payload)}"

private fun request(title: String, notes: String? = null): ShareDecodeResult =
    ShareDecodeResult.Payload(SharePayload.Request(SharedPrayer(title, notes)))

private fun card(title: String, requests: List<SharedPrayer>): ShareDecodeResult =
    ShareDecodeResult.Payload(SharePayload.Card(title, requests))

private fun encodedLink(payload: SharePayload): String = (ShareCodec.encode(payload) as ShareEncoding.Link).url

private fun requestRecord(title: String, details: String?) = PrayerRequestRecord(
    id = 1, prayerCardId = 1, title = title, details = details, canNotify = false,
    prayerFrequency = PrayerFrequency.Daily, isAnswered = false, answeredAtTicks = null,
    notifyHour = null, notifyMinute = null, notifyDayOfWeek = null, notifyDayOfMonth = null,
    notifyDateTicks = null, isImported = null, createdAtTicks = 0, updatedAtTicks = 0,
)

private fun cardRecord(title: String) = PrayerCardRecord(
    id = 1, title = title, canNotify = false, prayerFrequency = PrayerFrequency.Daily,
    isAnswered = false, isFavorite = false, isSystem = null, isImported = null, protectionMode = null,
    boxId = null, preArchiveBoxId = null, systemKey = null, createdAtTicks = 0, updatedAtTicks = 0,
)

class ShareCodecTests {
    private val fixtureNames = listOf(
        "request.url", "card.url", "oversize.prayercard",
        "swift-request.url", "swift-card.url",
        "legacy-request.url", "legacy-card.url", "uncompressed.url", "trailing-junk.url", "v3.url",
        "kotlin-request.url", "kotlin-card.url", "kotlin-oversize.prayercard",
    )

    @Test
    fun fixturesDecode() {
        for (name in fixtureNames) {
            val input = contractShare(name)
            val result = if (name.endsWith(".prayercard")) {
                ShareCodec.decode(file = input.readBytes())
            } else {
                ShareCodec.decode(link = input.readText().trim())
            }
            assertEquals(name, expectedResult(name.substringBeforeLast('.')), result)
        }
    }

    @Test
    fun encodeRequestRoundTrips() {
        val url = encodedLink(SharePayload.Request(SharedPrayer("Mom\u2019s knee", "Rest")))
        assertTrue(url.startsWith("$SHARE_BASE/r?v=2&d=z."))
        assertEquals(request("Mom's knee", "Rest"), ShareCodec.decode(link = url))
    }

    @Test
    fun encodeCardRoundTrips() {
        val requests = listOf(SharedPrayer("One", "a"), SharedPrayer("Two", null))
        val url = encodedLink(SharePayload.Card("Card", requests))
        assertTrue(url.startsWith("$SHARE_BASE/c?v=2&d=z."))
        assertTrue(url.length <= ShareCodec.maxLinkLength)
        assertEquals(card("Card", requests), ShareCodec.decode(link = url))
    }

    @Test
    fun oversizeCardEncodesFile() {
        val requests = List(100) { SharedPrayer(UUID.randomUUID().toString(), UUID.randomUUID().toString()) }
        val encoded = ShareCodec.encode(SharePayload.Card("Big", requests)) as ShareEncoding.File
        assertEquals(card("Big", requests), ShareCodec.decode(file = encoded.data))
    }

    @Test
    fun linkIsUsedUpToTheMaximumLength() {
        val random = Random(1)
        val notes = StringBuilder()
        var longest = 0
        while (true) {
            notes.append(('a'..'z').random(random))
            val encoded = ShareCodec.encode(SharePayload.Request(SharedPrayer("T", notes.toString())))
            if (encoded is ShareEncoding.File) {
                val asLink = "$SHARE_BASE/r?v=2&d=z.${ShareCodec.base64URL(encoded.data)}"
                assertTrue(asLink.length > ShareCodec.maxLinkLength)
                break
            }
            longest = (encoded as ShareEncoding.Link).url.length
            assertTrue(longest <= ShareCodec.maxLinkLength)
        }
        assertTrue(longest > ShareCodec.maxLinkLength - 8)
    }

    @Test
    fun encodedJsonHoldsTheWireKeys() {
        val prayer = SharedPrayer("\u201Ca\u201D /b", null)
        assertEquals(
            """{"notes":"","title":"\"a\" /b"}""",
            ShareCodec.json(SharePayload.Request(prayer)).decodeToString(),
        )
        assertEquals(
            """{"requests":[{"notes":"","title":"\"a\" /b"}],"title":"C's"}""",
            ShareCodec.json(SharePayload.Card("C\u2019s", listOf(prayer))).decodeToString(),
        )
    }

    @Test
    fun recordsEncodeTheirTitlesAndDetails() {
        val prayer = requestRecord("P", "D")
        assertEquals(
            ShareCodec.encode(SharePayload.Request(SharedPrayer("P", "D"))),
            ShareCodec.encode(request = prayer),
        )
        assertEquals(
            ShareCodec.encode(SharePayload.Card("C", listOf(SharedPrayer("P", "D")))),
            ShareCodec.encode(card = cardRecord("C"), prayers = listOf(prayer)),
        )
    }

    @Test
    fun nilNotesEncodeEmptyString() {
        val payload = SharePayload.Request(SharedPrayer("T", null))
        assertTrue(ShareCodec.json(payload).decodeToString().contains("\"notes\":\"\""))
        assertEquals(request("T"), ShareCodec.decode(link = encodedLink(payload)))
    }

    @Test
    fun invalidPayloads() {
        val good = gzipped("""{"title":"T","notes":""}""")
        val flipped = good.copyOf()
        flipped[flipped.size - 8] = (flipped[flipped.size - 8].toInt() xor 0xFF).toByte()

        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(link = "$SHARE_BASE/r?v=2&d=A"))
        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(link = "$SHARE_BASE/r?v=2&d=z.A"))
        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(link = link("r", "hello world".encodeToByteArray())))
        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(link = link("r", gzipped("not json"))))
        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(link = link("r", flipped)))
        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(file = byteArrayOf()))
        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(file = byteArrayOf(1, 2, 3)))
        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(file = flipped))
        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(file = gzipped("not json")))
    }

    @Test
    fun damagedStreamsAreInvalid() {
        val good = gzipped("""{"title":"T","notes":""}""")
        val wrongLength = good.copyOf()
        wrongLength[wrongLength.size - 4] = (wrongLength[wrongLength.size - 4] + 1).toByte()
        val empty = gzipped("")
        val cases = mapOf(
            "wrong length" to wrongLength,
            "trailing byte" to good + 0,
            "trailing text" to good + "junk".encodeToByteArray(),
            "second member" to good + gzipped(" "),
            "truncated trailer" to good.copyOf(good.size - 3),
            "truncated stream" to good.copyOf(good.size / 2),
            "header only" to good.copyOf(10),
            // Each member that follows another is one more stack frame in `GZIPInputStream`.
            "many empty members" to ByteArray(empty.size * 50_000) { empty[it % empty.size] },
        )
        for ((name, data) in cases) {
            assertEquals(name, ShareDecodeResult.Invalid, ShareCodec.decode(file = data))
            assertEquals(name, ShareDecodeResult.Invalid, ShareCodec.decode(link = link("r", data)))
        }
    }

    @Test
    fun damagedJsonIsInvalid() {
        val deep = "[".repeat(100_000) + "]".repeat(100_000)
        val cases = listOf(
            deep,
            """{"title":"T","extra":$deep}""",
            """{"title":"T","extra":nope}""",
            """{"title":"T",}""",
            """["T"]""",
            "\"T\"",
            "null",
            "1",
            """{"title":1}""",
            """{"title":true}""",
            """{"title":"T","notes":{}}""",
            """{"title":" ","notes":2}""",
        )
        for (json in cases) {
            assertEquals(json.take(60), ShareDecodeResult.Invalid, ShareCodec.decode(file = gzipped(json)))
            assertEquals(json.take(60), ShareDecodeResult.Invalid, ShareCodec.decode(link = link("r", gzipped(json))))
        }
        val cards = listOf(
            """{"title":"C","requests":{}}""",
            """{"title":"C","requests":[1]}""",
            """{"title":"C","requests":[{"title":[]}]}""",
        )
        for (json in cards) {
            assertEquals(json, ShareDecodeResult.Invalid, ShareCodec.decode(file = gzipped(json)))
            assertEquals(json, ShareDecodeResult.Invalid, ShareCodec.decode(link = link("c", gzipped(json))))
        }
        val notUtf8 = "{\"title\":\"".encodeToByteArray() + 0xFF.toByte() + "\"}".encodeToByteArray()
        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(file = Gzip.compress(notUtf8)))
        // `null`, an object and text that is not Base64 where the old links hold an array.
        for (requests in listOf("bnVsbA", "e30", "!!")) {
            val url = "$SHARE_BASE/c?title=C&requests=$requests"
            assertEquals(requests, ShareDecodeResult.Invalid, ShareCodec.decode(link = url))
        }
    }

    @Test
    fun byteOrderMarkIsAccepted() {
        val json = "\uFEFF{\"title\":\"T\",\"notes\":null,\"extra\":[-1.5e+2,true,false,null]}"
        assertEquals(request("T"), ShareCodec.decode(file = gzipped(json)))
    }

    @Test
    fun decodedTextHasStraightQuotesAndUntitledEntriesAreSkipped() {
        val json = """{"title":"\u201CC\u201D","requests":[null,{"notes":"x"},{"title":null},
            {"title":" \u00a0"},{"title":"\u2018a","notes":""},{"title":"b","notes":"\u2019"}]}"""
        assertEquals(
            card("\"C\"", listOf(SharedPrayer("'a", null), SharedPrayer("b", "'"))),
            ShareCodec.decode(file = gzipped(json)),
        )
    }

    @Test
    fun emptyPayloads() {
        val cases = listOf(
            """{"title":"C","requests":[]}""",
            """{"title":"C","requests":null}""",
            """{"title":"C","requests":[{"title":" ","notes":"x"}]}""",
            """{"title":"  ","requests":[{"title":"a"}]}""",
            """{"title":"  ","notes":"x"}""",
            "{}",
        )
        for (json in cases) {
            assertEquals(json, ShareDecodeResult.Empty, ShareCodec.decode(file = gzipped(json)))
        }
    }

    @Test
    fun gzipBombIsRejected() {
        val bomb = Gzip.compress(ByteArray(2 * 1_048_576))
        assertTrue(bomb.size < 10_000)
        assertThrows(GzipError::class.java) { Gzip.decompress(bomb) }
        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(file = bomb))
        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(link = link("r", bomb)))
    }

    @Test
    fun oversizeFileIsRejected() {
        val data = gzipped("""{"title":"T"}""").copyOf(ShareCodec.maxFileBytes + 1)
        assertEquals(ShareDecodeResult.Invalid, ShareCodec.decode(file = data))
    }

    @Test
    fun decompressCapIsAParameter() {
        val packed = Gzip.compress(ByteArray(5000) { 7 })
        assertThrows(GzipError::class.java) { Gzip.decompress(packed, maxOutputBytes = 4999) }
        assertArrayEquals(ByteArray(5000) { 7 }, Gzip.decompress(packed, maxOutputBytes = 5000))
    }

    @Test
    fun rawInflateStopsAtTheCap() {
        val deflated = rawDeflate(ByteArray(8 * 1_048_576))
        assertThrows(GzipError::class.java) { Gzip.rawInflate(deflated, maxOutputBytes = 1_048_576) }
        assertEquals(8 * 1_048_576, Gzip.rawInflate(deflated, maxOutputBytes = 8 * 1_048_576).size)
    }

    @Test
    fun truncatedDeflateStreamIsRejected() {
        val deflated = rawDeflate(ByteArray(4000) { (it % 251).toByte() })
        assertThrows(GzipError::class.java) {
            Gzip.rawInflate(deflated.copyOf(deflated.size / 2), maxOutputBytes = 1 shl 20)
        }
    }

    @Test
    fun notAShareLink() {
        val links = listOf(
            "$SHARE_BASE/x?v=2&d=abc",
            "https://example.com/share/r?v=2&d=abc",
            "https://example.com/share/r?v=3",
            "example.com",
            "",
            "not a link",
            "practicingprayerapp.com/share/r?title=a",
            "$SHARE_BASE/r?v=2",
            "$SHARE_BASE/r?d=%20&title=%20",
            "$SHARE_BASE/c?v=2",
            "$SHARE_BASE/c?title=C",
        )
        for (text in links) {
            assertEquals(text, ShareDecodeResult.NotAShareLink, ShareCodec.decode(link = text))
        }
    }

    @Test
    fun newerVersionWhateverThePath() {
        val links = listOf(
            "$SHARE_BASE/r?v=3",
            "$SHARE_BASE/x?v=+10",
            "https://practicingprayerapp.com/about?v=3",
            "HTTPS://PracticingPrayerApp.COM?v=%203",
        )
        for (text in links) {
            assertEquals(text, ShareDecodeResult.NewerVersion, ShareCodec.decode(link = text))
        }
    }

    @Test
    fun hostileLinksStayAsWritten() {
        val titles = mapOf(
            "a b" to "a b",
            "\"a\"" to "\"a\"",
            "100%" to "100%",
            "%zz+1" to "%zz 1",
            "%FF" to "%FF",
            "caf%C3%A9" to "caf\u00E9",
        )
        for ((written, title) in titles) {
            assertEquals(written, request(title), ShareCodec.decode(link = "$SHARE_BASE/r?title=$written"))
        }
        for (text in listOf("%", "://", "https://", "https://[", "?#", "https://practicingprayerapp.com:x/share/r")) {
            assertEquals(text, ShareDecodeResult.NotAShareLink, ShareCodec.decode(link = text))
        }
    }

    @Test
    fun plusIsASpaceAndTheFirstRepeatedKeyWins() {
        assertEquals(request("a b", "c"), ShareCodec.decode(link = "$SHARE_BASE/r/?title=a+b&title=x&notes=c#title=y"))
    }

    @Test
    fun writeSwiftFixtures() {
        val path = System.getenv(FIXTURE_VARIABLE)
        assumeTrue(path != null)
        val directory = File(path!!)
        for ((name, payload) in listOf(
            "kotlin-request.url" to SharePayload.Request(swiftRequest),
            "kotlin-card.url" to SharePayload.Card(SWIFT_CARD_TITLE, swiftCardRequests),
        )) {
            File(directory, name).writeText(encodedLink(payload) + "\n")
        }
        val oversize = (expectedResult("oversize") as ShareDecodeResult.Payload).payload
        File(directory, "kotlin-oversize.prayercard")
            .writeBytes((ShareCodec.encode(oversize) as ShareEncoding.File).data)
    }
}
