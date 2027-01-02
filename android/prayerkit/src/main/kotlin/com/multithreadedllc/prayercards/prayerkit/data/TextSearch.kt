package com.multithreadedllc.prayercards.prayerkit.data

import java.util.BitSet
import java.util.Locale

/**
 * How a search and the tag picker compare text: by Unicode full case folding with no locale, so that "ss"
 * finds "ß" and the reverse. Accents count, and composed and decomposed letters are the same.
 */
object TextSearch {
    private const val DOTLESS_I = 0x131

    /** True when [text] holds [query]. Every text holds an empty query. */
    fun contains(text: String, query: String): Boolean {
        val searched = fold(text)
        val sought = fold(query).text
        var at = searched.text.indexOf(sought)
        while (at >= 0) {
            // A match that starts or ends inside a folded letter, as "s" would in "ß", is none.
            if (searched.letterEnds[at] && searched.letterEnds[at + sought.length]) return true
            at = searched.text.indexOf(sought, at + 1)
        }
        return false
    }

    /** True when [a] and [b] are the same whole text under the folding of [contains]. */
    fun areEqual(a: String, b: String): Boolean = fold(a).text == fold(b).text

    /** [letterEnds] holds the start of [text] and where the fold of each code point ends in it. */
    private class Folded(val text: String, val letterEnds: BitSet)

    private fun fold(text: String): Folded {
        val composed = TextOrder.composed(text)
        val folded = StringBuilder(composed.length)
        val letterEnds = BitSet()
        letterEnds.set(0)
        var at = 0
        while (at < composed.length) {
            val codePoint = composed.codePointAt(at)
            at += Character.charCount(codePoint)
            folded.append(foldLetter(codePoint))
            letterEnds.set(folded.length)
        }
        return Folded(folded.toString(), letterEnds)
    }

    private fun foldLetter(codePoint: Int): String {
        val letter = String(Character.toChars(codePoint))
        // The case mappings would turn the dotless i into "i", which full case folding does not.
        if (codePoint == DOTLESS_I) return letter
        // Lowercase first, so that "ẞ" becomes "ß" before the uppercase mapping spells it out.
        return letter.lowercase(Locale.ROOT).uppercase(Locale.ROOT).lowercase(Locale.ROOT)
    }
}
