package com.multithreadedllc.prayercards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private val ROWS = listOf("a", "b", "c", "d")

internal class ListFocusTests {
    private fun focus(after: List<String>, focused: String, before: List<String> = ROWS, none: String = STATE_WORDS) =
        replacementFocus(before, after, focused, none)

    @Test
    fun aRowThatStaysKeepsFocus() {
        assertEquals("b", focus(ROWS, "b"))
    }

    @Test
    fun aRowThatMovesInTheOrderKeepsFocus() {
        assertEquals("b", focus(listOf("d", "c", "a", "b"), "b"))
    }

    @Test
    fun aRowThatLeavesTheMiddleGivesFocusToTheOneThatMovedUp() {
        assertEquals("c", focus(listOf("a", "c", "d"), "b"))
    }

    @Test
    fun aRowThatLeavesTheEndGivesFocusToTheOneBefore() {
        assertEquals("c", focus(listOf("a", "b", "c"), "d"))
    }

    @Test
    fun theOnlyRowLeavesFocusOnTheWordsOfTheEmptyList() {
        assertEquals(STATE_WORDS, focus(emptyList(), "a", before = listOf("a")))
    }

    @Test
    fun severalRowsThatLeaveAtOnceGiveFocusToTheFirstLaterRowLeft() {
        assertEquals("d", focus(listOf("a", "d"), "b"))
    }

    @Test
    fun severalRowsThatLeaveFromTheEndGiveFocusToTheLastEarlierRowLeft() {
        assertEquals("a", focus(listOf("a"), "c"))
    }

    @Test
    fun aCardPageWithNoPrayerRowLeftGivesFocusToItsAnsweredLine() {
        assertEquals("answered", focus(emptyList(), "a", before = listOf("a"), none = "answered"))
    }

    @Test
    fun whatIsNoRowOfTheListGetsNoPlace() {
        assertNull(focus(listOf("a"), "new-prayer"))
    }
}
