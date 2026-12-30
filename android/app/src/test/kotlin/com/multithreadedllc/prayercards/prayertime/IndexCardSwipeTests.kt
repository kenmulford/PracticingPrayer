package com.multithreadedllc.prayercards.prayertime

import org.junit.Assert.assertEquals
import org.junit.Test

internal class IndexCardSwipeTests {
    @Test
    fun aDragSwipesOnlyWhenItGoesFarEnoughAndMoreAcrossThanDown() {
        listOf(
            Triple(-120f, 0f, IndexCardSwipe.Next),
            Triple(120f, 20f, IndexCardSwipe.Previous),
            Triple(-40f, 0f, null),
            Triple(20f, 0f, null),
            Triple(80f, 200f, null),
            Triple(-80f, -200f, null),
            Triple(0f, -300f, null),
        ).forEach { (toEnd, down, swipe) ->
            assertEquals("$toEnd, $down", swipe, IndexCardSwipe.pick(toEnd, down))
        }
    }

    @Test
    fun aDragOfExactlyFiftyMovesNothing() {
        assertEquals(null, IndexCardSwipe.pick(50f, 0f))
        assertEquals(null, IndexCardSwipe.pick(-50f, 0f))
        assertEquals(IndexCardSwipe.Previous, IndexCardSwipe.pick(50.5f, 0f))
        assertEquals(IndexCardSwipe.Next, IndexCardSwipe.pick(-50.5f, 0f))
    }

    @Test
    fun aDragAsFarDownAsAcrossMovesNothing() {
        assertEquals(null, IndexCardSwipe.pick(80f, 80f))
        assertEquals(null, IndexCardSwipe.pick(-80f, 80f))
        assertEquals(null, IndexCardSwipe.pick(-80f, -80f))
    }
}
