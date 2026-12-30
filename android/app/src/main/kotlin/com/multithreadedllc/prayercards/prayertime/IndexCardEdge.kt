package com.multithreadedllc.prayercards.prayertime

/** The sheets that show under Prayer Time's card, one for each face still to come. */
internal object IndexCardEdge {
    const val MOST = 3

    fun count(faceIndex: Int, faceCount: Int): Int = (faceCount - 1 - faceIndex).coerceIn(0, MOST)
}
