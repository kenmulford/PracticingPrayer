package com.multithreadedllc.prayercards.sharing

import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareCodec
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareDecodeResult
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val FOOTER = "(Shared via Practicing Prayer)"

private fun prayer(id: Long, title: String, details: String? = null, answered: Boolean = false) = PrayerRequestRecord(
    id = id,
    prayerCardId = 1,
    title = title,
    details = details,
    canNotify = false,
    prayerFrequency = PrayerFrequency.Daily,
    isAnswered = answered,
    answeredAtTicks = null,
    notifyHour = null,
    notifyMinute = null,
    notifyDayOfWeek = null,
    notifyDayOfMonth = null,
    notifyDateTicks = null,
    isImported = null,
    createdAtTicks = 0,
    updatedAtTicks = 0,
)

private fun card(title: String = "Family", mode: CardProtectionMode? = null) = PrayerCardRecord(
    id = 1,
    title = title,
    canNotify = false,
    prayerFrequency = PrayerFrequency.Daily,
    isAnswered = false,
    isFavorite = false,
    isSystem = null,
    isImported = null,
    protectionMode = mode,
    boxId = null,
    preArchiveBoxId = null,
    systemKey = null,
    createdAtTicks = 0,
    updatedAtTicks = 0,
)

private fun text(item: ShareItem?): String = (item?.content as? ShareItem.Content.Text)?.text.orEmpty()

class ShareItemBuilderTests {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun smallPrayerSharesText() {
        val item = ShareItemBuilder.prayer(prayer(1, "T", details = "D"))
        val body = text(item)
        val link = body.split("\n\n").first()

        assertTrue(link.startsWith("https://practicingprayerapp.com/share/r?v=2&d=z."))
        assertEquals("$link\n\nT\nD\n\n$FOOTER", body)
        assertEquals("T", item.title)
    }

    @Test
    fun smartQuotesNormalized() {
        val body = text(
            ShareItemBuilder.prayer(prayer(1, "God\u2019s \u201Cplan\u201D", details = "Mom\u2019s")),
        )

        assertTrue(body.contains("\nGod's \"plan\"\nMom's\n"))
    }

    @Test
    fun smallCardCountsActiveNonBlank() {
        val prayers = listOf(prayer(1, "One"), prayer(2, "Two"), prayer(3, "Done", answered = true), prayer(4, "   "))

        val body = text(ShareItemBuilder.card(card(), prayers))

        assertTrue(body.contains("/share/c?v=2&d=z."))
        assertTrue(body.endsWith("\n\nFamily\n+ 2 prayers\n\n$FOOTER"))
    }

    @Test
    fun cardWithOnePrayerIsSingular() {
        val body = text(ShareItemBuilder.card(card(), listOf(prayer(1, "One"))))

        assertTrue(body.contains("\n+ 1 prayer\n"))
    }

    @Test
    fun cardWithoutShareablePrayersIsNil() {
        assertNull(ShareItemBuilder.card(card(), listOf(prayer(1, "Done", answered = true))))
    }

    @Test
    fun largeCardSharesFile() {
        var seed = 42uL
        val letters = "abcdefghijklmnopqrstuvwxyz0123456789"
        val prayers = (0 until 80).map { index ->
            val title = String(
                CharArray(40) {
                    seed = seed * 6364136223846793005uL + 1442695040888963407uL
                    letters[((seed shr 33) % letters.length.toUInt()).toInt()]
                },
            )
            prayer(index.toLong(), title)
        }

        val content = ShareItemBuilder.card(card(), prayers)?.content

        assertTrue("expected a file", content is ShareItem.Content.File)
        val file = (content as ShareItem.Content.File).file
        assertEquals("Family", file.title)
        val payload = (ShareCodec.decode(file.data) as ShareDecodeResult.Payload).payload as SharePayload.Card
        assertEquals("Family", payload.title)
        assertEquals(80, payload.requests.size)
    }

    @Test
    fun writeKeepsOneFile() {
        val directory = folder.newFolder()
        directory.resolve("old.prayercard").writeBytes(byteArrayOf(1))

        val written = PrayerCardFile("Family", byteArrayOf(2, 3)).write(directory)

        assertEquals("Family.prayercard", written.name)
        assertEquals(listOf("Family.prayercard"), directory.list()?.toList())
        assertArrayEquals(byteArrayOf(2, 3), written.readBytes())
    }

    @Test
    fun writeCutsALongTitleToAFileNameThatFits() {
        // 255 bytes in UTF-8 hold the extension and 244 bytes of the title, cut between code points.
        val han = "\u7948"
        val prayingHands = "\uD83D\uDE4F"
        val cuts = listOf(
            han.repeat(100) to han.repeat(81),
            "a" + prayingHands.repeat(70) to "a" + prayingHands.repeat(60),
        )
        for ((title, name) in cuts) {
            val written = PrayerCardFile(title, byteArrayOf(2)).write(folder.newFolder())

            assertEquals("$name.prayercard", written.name)
        }
    }

    @Test
    fun sanitizedFileNameFallsBack() {
        assertEquals("shared-prayer", ShareItemBuilder.sanitizedFileName("/:"))
        assertEquals("abc", ShareItemBuilder.sanitizedFileName("a/b:c"))
        // Control and format characters, and then the ends are trimmed.
        assertEquals("ab", ShareItemBuilder.sanitizedFileName(" a\u0007\u200Eb\n "))
    }

    @Test
    fun protectedCardIsNotShareable() {
        assertFalse(ShareItemBuilder.isShareable(card(mode = CardProtectionMode.LockedVisible), box = null))
        assertFalse(ShareItemBuilder.isShareable(card(mode = CardProtectionMode.Hidden), box = null))
        assertTrue(ShareItemBuilder.isShareable(card(mode = CardProtectionMode.Unprotected), box = null))
    }
}
