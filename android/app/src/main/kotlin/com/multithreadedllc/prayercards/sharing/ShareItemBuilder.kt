package com.multithreadedllc.prayercards.sharing

import com.multithreadedllc.prayercards.prayerkit.cards.effectiveProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.protection.ProtectionPolicy
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareCodec
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareEncoding
import com.multithreadedllc.prayercards.prayerkit.sharing.TextNormalization
import com.multithreadedllc.prayercards.prayerkit.sharing.isUnicodeWhitespace

private const val FOOTER = "(Shared via Practicing Prayer)"

/** The words every platform sends, so they are not translated. */
object ShareItemBuilder {
    fun prayer(prayer: PrayerRequestRecord): ShareItem =
        item(prayer.title, ShareCodec.encode(prayer)) { link ->
            val details = prayer.details
                ?.takeUnless { it.all(Char::isUnicodeWhitespace) }
                ?.let { "\n${TextNormalization.normalizeQuotes(it)}" }
                .orEmpty()
            "$link\n\n${TextNormalization.normalizeQuotes(prayer.title)}$details\n\n$FOOTER"
        }

    /** Null when the card has no unanswered prayer with a title. */
    fun card(card: PrayerCardRecord, prayers: List<PrayerRequestRecord>): ShareItem? {
        val shared = prayers.filter { !it.isAnswered && !it.title.all(Char::isUnicodeWhitespace) }
        if (shared.isEmpty()) return null
        return item(card.title, ShareCodec.encode(card, shared)) { link ->
            val count = if (shared.size == 1) "1 prayer" else "${shared.size} prayers"
            "$link\n\n${TextNormalization.normalizeQuotes(card.title)}\n+ $count\n\n$FOOTER"
        }
    }

    /** [box] is the card's collection. */
    fun isShareable(card: PrayerCardRecord, box: CardBoxRecord?): Boolean =
        ProtectionPolicy.effectiveMode(card, box) == CardProtectionMode.Unprotected

    /** False for a card that is gone. Blocks. */
    fun isShareable(cardId: Long, database: PrayerDatabase): Boolean =
        database.effectiveProtectionMode(cardId) == CardProtectionMode.Unprotected

    fun sanitizedFileName(name: String): String {
        val cleaned = StringBuilder()
        // By code point, because a format character can take two chars.
        name.codePoints()
            .filter { it != '/'.code && it != ':'.code }
            .filter { Character.getType(it).toByte() != Character.CONTROL }
            .filter { Character.getType(it).toByte() != Character.FORMAT }
            .forEach { cleaned.appendCodePoint(it) }
        return cleaned.toString().trim { it.isUnicodeWhitespace() }.ifEmpty { "shared-prayer" }
    }

    private fun item(title: String, encoding: ShareEncoding, text: (link: String) -> String) = ShareItem(
        title,
        when (encoding) {
            is ShareEncoding.Link -> ShareItem.Content.Text(text(encoding.url))
            is ShareEncoding.File -> ShareItem.Content.File(PrayerCardFile(title, encoding.data))
        },
    )
}
