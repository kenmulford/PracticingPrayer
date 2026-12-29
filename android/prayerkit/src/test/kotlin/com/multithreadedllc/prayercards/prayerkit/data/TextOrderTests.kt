package com.multithreadedllc.prayercards.prayerkit.data

import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val COMPOSED = "\u00E9"
private const val DECOMPOSED = "e\u0301"

class TextOrderTests {
    private val localizedCaseInsensitive = TextOrder.localizedCaseInsensitive(Locale.US)
    private val localizedStandard = TextOrder.localizedStandard(Locale.US)
    private val caseInsensitive = TextOrder.caseInsensitive()
    private val all = listOf(localizedCaseInsensitive, localizedStandard, caseInsensitive)

    @Test
    fun caseIsIgnored() {
        assertEquals(0, localizedCaseInsensitive.compare("apple", "Apple"))
        assertEquals(0, caseInsensitive.compare("apple", "Apple"))
    }

    @Test
    fun applePrecedesBanana() {
        for (order in all) {
            assertEquals(listOf("apple", "Banana"), listOf("Banana", "apple").sortedWith(order))
        }
    }

    // The expected orders are those a Swift program printed for the three Swift calls.
    @Test
    fun accentedLettersSortAsTheSwiftCallsSortThem() {
        for (accented in listOf(COMPOSED, DECOMPOSED)) {
            val letters = listOf("z", accented, "f", "e")
            assertEquals(listOf("e", accented, "f", "z"), letters.sortedWith(localizedCaseInsensitive))
            assertEquals(listOf("e", accented, "f", "z"), letters.sortedWith(localizedStandard))
            assertEquals(listOf("e", "f", "z", accented), letters.sortedWith(caseInsensitive))
        }
    }

    @Test
    fun composedAndDecomposedAreEqual() {
        assertEquals(0, localizedCaseInsensitive.compare(COMPOSED, DECOMPOSED))
        assertEquals(0, caseInsensitive.compare(COMPOSED, DECOMPOSED))
    }

    @Test
    fun localizedStandardComparesNumbersByValue() {
        assertTrue(localizedStandard.compare("Week 2", "Week 10") < 0)
        assertTrue(localizedStandard.compare("Week 10", "Week 2") > 0)
        assertTrue(localizedStandard.compare("Week 99999999999999999999", "Week 100000000000000000000") < 0)
        assertTrue(localizedStandard.compare("2 Samuel 10", "10 Samuel 2") < 0)
    }

    @Test
    fun localizedStandardBreaksATieByCase() {
        assertTrue(localizedStandard.compare("apple", "Apple") < 0)
        assertEquals(0, localizedStandard.compare("apple", "apple"))
    }
}
