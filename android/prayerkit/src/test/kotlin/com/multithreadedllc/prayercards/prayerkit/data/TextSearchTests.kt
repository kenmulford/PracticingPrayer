package com.multithreadedllc.prayercards.prayerkit.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val COMPOSED = "\u00E9"
private const val DECOMPOSED = "e\u0301"
private const val SHARP_S = "\u00DF"
private const val CAPITAL_SHARP_S = "\u1E9E"
private const val DOTLESS_I = "\u0131"

class TextSearchTests {
    private fun assertFinds(text: String, vararg queries: String) {
        for (query in queries) assertTrue("\"$query\" in \"$text\"", TextSearch.contains(text, query))
    }

    private fun assertDoesNotFind(text: String, vararg queries: String) {
        for (query in queries) assertFalse("\"$query\" in \"$text\"", TextSearch.contains(text, query))
    }

    @Test
    fun sharpSIsFoundByDoubleS() {
        for (sharp in listOf(SHARP_S, CAPITAL_SHARP_S)) {
            assertFinds("Stra${sharp}e", "STRASSE", "strasse", "Stra$SHARP_S", "Stra$CAPITAL_SHARP_S", "Stra")
        }
    }

    @Test
    fun doubleSIsFoundBySharpS() {
        for (text in listOf("Strasse", "STRASSE")) {
            assertFinds(text, "stra${SHARP_S}e", "STRA${CAPITAL_SHARP_S}E", SHARP_S, CAPITAL_SHARP_S)
        }
    }

    @Test
    fun aMatchStartsAndEndsBetweenLettersOfTheText() {
        assertDoesNotFind("Stra${SHARP_S}e", "Stras", "se")
        assertDoesNotFind("Ma$SHARP_S", "s", "as")
        assertFinds("Ma$SHARP_S", "ss", "ass")
    }

    @Test
    fun aLaterMatchIsFoundAfterOneInsideALetter() {
        assertFinds("${SHARP_S}s", "s")
        assertFinds("${SHARP_S}a Sam", "sa")
    }

    @Test
    fun theDotlessIIsNotAnI() {
        assertDoesNotFind("K${DOTLESS_I}r", "i", "I", "kir")
        assertFinds("K${DOTLESS_I}r", DOTLESS_I, "k${DOTLESS_I}R")
        assertDoesNotFind("Kir", DOTLESS_I)
    }

    @Test
    fun aSigmaIsTheSameWhereverItStands() {
        assertFinds("\u039F\u0394\u039F\u03A3", "\u03BF\u03B4\u03BF\u03C2", "\u03BF\u03B4\u03BF\u03C3")
    }

    @Test
    fun accentsCountAndCompositionDoesNot() {
        assertDoesNotFind("Ren$COMPOSED", "rene")
        assertDoesNotFind("Ren$DECOMPOSED", "rene")
        assertFinds("Ren$COMPOSED", "REN$DECOMPOSED")
        assertFinds("Ren$DECOMPOSED", "REN$COMPOSED")
    }

    @Test
    fun anEmptyQueryIsHeldByEveryText() {
        assertFinds("", "")
        assertFinds("Ma$SHARP_S", "")
    }

    @Test
    fun wholeTextsAreEqualUnderTheSameFolding() {
        assertTrue(TextSearch.areEqual("STRASSE", "Stra${SHARP_S}e"))
        assertTrue(TextSearch.areEqual("Stra${CAPITAL_SHARP_S}e", "strasse"))
        assertTrue(TextSearch.areEqual("Ren$COMPOSED", "ren$DECOMPOSED"))
        assertFalse(TextSearch.areEqual("Strasse", "Stra"))
        assertFalse(TextSearch.areEqual("Ren$COMPOSED", "Rene"))
        assertFalse(TextSearch.areEqual(DOTLESS_I, "i"))
    }
}
