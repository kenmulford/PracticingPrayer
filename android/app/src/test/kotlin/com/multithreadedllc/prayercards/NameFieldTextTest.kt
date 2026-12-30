package com.multithreadedllc.prayercards

import java.time.LocalDate
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NameFieldTextTest {
    @Test
    fun anEditThatAddsNoLineBreakIsLeftAlone() {
        assertNull(lineBreakEdit("Sarah", "Sarah M"))
        assertNull(lineBreakEdit("Sarah M", "Sarah"))
        assertNull("a stored break", lineBreakEdit("Stored\nname", "Stored\nnames"))
    }

    @Test
    fun aReturnAloneUndoesTheEditAndRunsTheAction() {
        assertEquals(LineBreakEdit(6, 7, null, true), lineBreakEdit("Hello World", "Hello \n"))
        assertEquals(LineBreakEdit(5, 7, null, true), lineBreakEdit("Sarah", "Sarah\r\n"))
    }

    @Test
    fun aBreakThatIsOnlyTheLastCharacterAddedIsDroppedAndRunsTheAction() {
        assertEquals("the", applied("teh", "the\n"))
        assertEquals("Sarah Mitchell", applied("", "Sarah Mitchell\r\n"))
        assertEquals(true, lineBreakEdit("", "Sarah\u2029")?.runsAction)
    }

    @Test
    fun otherwiseEachRunOfLineBreaksBecomesOneSpace() {
        assertEquals("one two three", applied("", "one\n\n\r\ntwo\u2028three"))
        assertEquals("a b c d e ", applied("", "a\u000Bb\u000Cc\rd\u0085e\n\n"))
        assertEquals("first one two name", applied("first name", "first one\ntwo name"))
        assertEquals(false, lineBreakEdit("", "one\ntwo")?.runsAction)
    }

    @Test
    fun aDayKeepsItsDateInEveryTimeZone() {
        val day = LocalDate.of(2026, 3, 8)
        val zone = TimeZone.getDefault()
        try {
            listOf("Pacific/Kiritimati", "Pacific/Pago_Pago", "America/Havana").forEach {
                TimeZone.setDefault(TimeZone.getTimeZone(it))

                assertEquals(it, 1_772_928_000_000L, day.toPickerMillis())
                assertEquals(it, day, pickerDay(day.toPickerMillis()))
            }
        } finally {
            TimeZone.setDefault(zone)
        }
    }

    /** The new text once the edit that keeps it one line is made. */
    private fun applied(old: String, new: String): String {
        val edit = checkNotNull(lineBreakEdit(old, new))
        return new.replaceRange(edit.start, edit.end, checkNotNull(edit.replacement))
    }
}
