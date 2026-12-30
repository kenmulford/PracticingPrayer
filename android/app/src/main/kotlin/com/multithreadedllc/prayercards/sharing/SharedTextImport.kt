package com.multithreadedllc.prayercards.sharing

import com.multithreadedllc.prayercards.prayerkit.`import`.TextSelectionParser
import com.multithreadedllc.prayercards.prayerkit.sharing.ImportBreadcrumbToken
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayloadClassifier
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** What text that another app selected or shared becomes: a card to confirm or a failure to report. */
object SharedTextImport {
    /** [text] is null when the intent carried none. [dateFormatter] writes the default card title's day. */
    fun content(
        text: CharSequence?,
        now: LocalDateTime,
        dateFormatter: DateTimeFormatter,
    ): InboundShareHandler.Content {
        // The plain string only, so styled text imports as the same text without its styles.
        val result = SharePayloadClassifier.classify(text?.toString(), attributedString = null, rawBytes = null)
        return when (result) {
            is SharePayloadClassifier.Result.Text -> {
                val parsed = TextSelectionParser.parse(result.text, now, dateFormatter)
                InboundShareHandler.Content.Payload(
                    SharePayload.Card(parsed.suggestedCardTitle, parsed.prayers),
                )
            }
            is SharePayloadClassifier.Result.Failure -> InboundShareHandler.Content.Failed(
                when (result.token) {
                    ImportBreadcrumbToken.Oversized -> InboundShareHandler.Failure.PayloadTooLarge
                    // Unsupported is what no text at all gives.
                    ImportBreadcrumbToken.EmptyText,
                    ImportBreadcrumbToken.UnsupportedType,
                    -> InboundShareHandler.Failure.EmptyText
                },
            )
        }
    }
}
