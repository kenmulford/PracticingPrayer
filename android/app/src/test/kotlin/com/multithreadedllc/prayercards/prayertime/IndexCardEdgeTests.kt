package com.multithreadedllc.prayercards.prayertime

import org.junit.Assert.assertEquals
import org.junit.Test

internal class IndexCardEdgeTests {
    @Test
    fun oneEdgeShowsForEachFaceStillToComeThreeAtMost() {
        listOf(
            Triple(0, 1, 0),
            Triple(0, 2, 1),
            Triple(0, 3, 2),
            Triple(0, 4, 3),
            Triple(0, 9, 3),
            Triple(7, 9, 1),
            Triple(8, 9, 0),
            Triple(9, 9, 0),
        ).forEach { (faceIndex, faceCount, edges) ->
            assertEquals("$faceIndex of $faceCount", edges, IndexCardEdge.count(faceIndex, faceCount))
        }
    }
}
