package com.multithreadedllc.prayercards.prayerkit.sharing

import org.junit.Assert.assertEquals
import org.junit.Test

class TextNormalizationTests {
    @Test
    fun curlyQuotesBecomeAscii() {
        assertEquals("'a' \"b\"", TextNormalization.normalizeQuotes("\u2018a\u2019 \u201Cb\u201D"))
    }

    @Test
    fun collapseWhitespaceCollapsesAndTrims() {
        assertEquals("a b", TextNormalization.collapseWhitespace("  a \t\n b  "))
        assertEquals("a b c d", TextNormalization.collapseWhitespace("\u00A0a\u00A0\u2003b\u2028c\u3000\u0085d\u202F"))
        assertEquals("", TextNormalization.collapseWhitespace(" \n "))
    }

    @Test
    fun collapseWhitespaceTrimsZeroWidthSpacesAndKeepsThemBetweenLetters() {
        assertEquals("a\u200Bb c\u200Dd", TextNormalization.collapseWhitespace("\u200B a\u200Bb  c\u200Dd\u200B "))
        assertEquals("", TextNormalization.collapseWhitespace("\u200B \u200B"))
    }
}
