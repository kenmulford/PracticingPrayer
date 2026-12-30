package com.multithreadedllc.prayercards.sharing

import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayloadClassifier
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class SharedTextImportTests {
    private val now = LocalDateTime.of(2026, 5, 3, 9, 0)
    private val dateFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)

    private fun content(text: CharSequence?) = SharedTextImport.content(text, now, dateFormatter)

    private fun card(text: CharSequence?) =
        (content(text) as InboundShareHandler.Content.Payload).payload as SharePayload.Card

    private fun failed(failure: InboundShareHandler.Failure) = InboundShareHandler.Content.Failed(failure)

    @Test
    fun textBuildsACardPayloadWithItsSuggestedTitle() {
        val expected = SharePayload.Card(
            "Morning List",
            listOf(SharedPrayer("Heal Ann", null), SharedPrayer("Guide Ben", null)),
        )

        assertEquals(expected, card("MORNING LIST\n- Heal Ann\n- Guide Ben"))
    }

    @Test
    fun textWithNoHeaderTakesTheDefaultTitle() {
        assertEquals(SharePayload.Card("Imported May 3", listOf(SharedPrayer("Heal Ann", null))), card("Heal Ann"))
    }

    @Test
    fun aCharSequenceThatIsNotAStringImportsAsItsPlainString() {
        assertEquals(card("Heal Ann"), card(StringBuilder("Heal Ann")))
    }

    @Test
    fun decomposedTextIsComposed() {
        assertEquals(listOf(SharedPrayer("Ren\u00E9e", null)), card("Rene\u0301e").requests)
    }

    @Test
    fun composedTextOfExactlyTheLimitIsAccepted() {
        // Two bytes each once composed, and three before it, so only the composed size is within the limit.
        val text = "e\u0301".repeat(SharePayloadClassifier.maxPayloadBytes / 2)

        assertEquals(1, card(text).requests.size)
    }

    @Test
    fun composedTextOverTheLimitIsTooLong() {
        val text = "\u00E9".repeat(SharePayloadClassifier.maxPayloadBytes / 2) + "a"

        assertEquals(failed(InboundShareHandler.Failure.PayloadTooLarge), content(text))
    }

    @Test
    fun blankTextIsNoText() {
        for (text in listOf("", "   ", " \n\t\u00A0")) {
            assertEquals(failed(InboundShareHandler.Failure.EmptyText), content(text))
        }
    }

    @Test
    fun noTextAtAllIsNoText() {
        assertEquals(failed(InboundShareHandler.Failure.EmptyText), content(null))
    }
}
