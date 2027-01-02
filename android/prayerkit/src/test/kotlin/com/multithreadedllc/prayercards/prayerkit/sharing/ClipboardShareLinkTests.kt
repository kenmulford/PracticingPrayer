package com.multithreadedllc.prayercards.prayerkit.sharing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClipboardShareLinkTests {
    private val base = "https://practicingprayerapp.com/share"

    @Test
    fun cutsAtFirstWhitespace() {
        assertEquals("$base/r?v=2&d=abc", ClipboardShareLink.importableURL("  $base/r?v=2&d=abc\nPray"))
        assertEquals("$base/r?d=abc", ClipboardShareLink.importableURL("\u00A0\n$base/r?d=abc\u00A0Pray"))
    }

    @Test
    fun rejectsNonShareText() {
        val texts = listOf(
            null,
            "",
            "   ",
            "hello",
            "Pray $base/r?d=abc",
            "$base/x?d=abc",
            "$base/r",
            "$base/r?d=&title=%20",
            "$base/r?d",
            "$base/c?title=a",
            "$base/c?requests=b",
            "https://example.com/share/r?d=abc",
        )
        for (text in texts) {
            assertNull(text, ClipboardShareLink.importableURL(text))
        }
    }

    @Test
    fun cardWithTitleAndRequests() {
        val url = "$base/c?title=a&requests=b"
        assertEquals(url, ClipboardShareLink.importableURL(url))
    }

    @Test
    fun plusIsKeptAndAnyNonBlankValueOfAKeyCounts() {
        for (url in listOf("$base/r?title=+", "$base/r?d=&d=abc", "$base/c?d=abc", "$base/r?title=100%")) {
            assertEquals(url, ClipboardShareLink.importableURL(url))
        }
    }

    @Test
    fun aZeroWidthSpaceIsText() {
        assertNull(ClipboardShareLink.importableURL("\u200B$base/r?d=abc"))
        val url = "$base/r?title=\u200B"
        assertEquals(url, ClipboardShareLink.importableURL(url))
    }
}
