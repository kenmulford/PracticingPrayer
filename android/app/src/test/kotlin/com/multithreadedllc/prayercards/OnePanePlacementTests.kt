package com.multithreadedllc.prayercards

import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class OnePanePlacementTests {
    private val phone = DpSize(412.dp, 915.dp)
    private val tablet = DpSize(1280.dp, 800.dp)

    // An open foldable, with its fold upright or level across the middle.
    private val foldable = DpSize(840.dp, 900.dp)
    private val upright = DpRect(left = 420.dp, top = 0.dp, right = 420.dp, bottom = 900.dp)
    private val level = DpRect(left = 0.dp, top = 450.dp, right = 840.dp, bottom = 450.dp)

    @Test
    fun aNarrowWindowIsUsedWhole() {
        assertEquals(OnePanePlacement.WholeWindow, OnePanePlacement.pick(phone, fold = null))
    }

    @Test
    fun aWideWindowIsUsedWhole() {
        assertEquals(OnePanePlacement.WholeWindow, OnePanePlacement.pick(tablet, fold = null))
    }

    @Test
    fun aFlatCreaseLeavesTheWholeWindowEitherWay() {
        listOf(upright to true, level to false).forEach { (bounds, runsTopToBottom) ->
            val crease = FoldLayout.Fold(bounds, runsTopToBottom, isHalfFolded = false)

            assertEquals(OnePanePlacement.WholeWindow, OnePanePlacement.pick(foldable, crease))
        }
    }

    @Test
    fun aFlatHingeThatSeparatesMovesToTheStartOfTheHinge() {
        val hinge = FoldLayout.Fold(
            bounds = DpRect(left = 405.dp, top = 0.dp, right = 435.dp, bottom = 900.dp),
            runsTopToBottom = true,
            isHalfFolded = false,
            isSeparating = true,
        )

        assertEquals(OnePanePlacement.StartHalf(beyond = 435.dp), OnePanePlacement.pick(foldable, hinge))
    }

    @Test
    fun anUprightHalfFoldMovesToTheHalfAtTheStart() {
        val fold = FoldLayout.Fold(upright, runsTopToBottom = true, isHalfFolded = true)

        // The half ends 4 dp short of the fold's middle, at 416 dp.
        assertEquals(OnePanePlacement.StartHalf(beyond = 424.dp), OnePanePlacement.pick(foldable, fold))
    }

    @Test
    fun aLevelHalfFoldMovesToTheHalfAbove() {
        val fold = FoldLayout.Fold(level, runsTopToBottom = false, isHalfFolded = true)

        assertEquals(OnePanePlacement.HalfAbove(height = 446.dp), OnePanePlacement.pick(foldable, fold))
    }
}
