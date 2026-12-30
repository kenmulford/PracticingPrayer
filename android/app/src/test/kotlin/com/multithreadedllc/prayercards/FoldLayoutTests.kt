package com.multithreadedllc.prayercards

import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.FoldLayout.Arrangement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldLayoutTests {
    // An open foldable's hinge, upright across the middle of the window and level across it.
    private val upright = DpRect(left = 425.dp, top = 0.dp, right = 425.dp, bottom = 883.dp)
    private val level = DpRect(left = 0.dp, top = 425.dp, right = 883.dp, bottom = 425.dp)

    @Test
    fun nothingIsReadBeforeTheFirstWindow() {
        assertEquals(FoldLayout(Arrangement.OneColumn, fold = null, hasRail = false), FoldLayout())
    }

    @Test
    fun aWindowUnder600DpHasNoRail() {
        assertFalse(pick(width = 599, fold = null).hasRail)
    }

    @Test
    fun aWindow600DpWideHasTheRailAtAnyHeight() {
        assertTrue(FoldLayout.pick(DpSize(600.dp, 300.dp), fold = null).hasRail)
    }

    @Test
    fun withNoFoldAWindowUnder840DpIsOneColumn() {
        assertEquals(Arrangement.OneColumn, pick(width = 839, fold = null).arrangement)
    }

    @Test
    fun withNoFoldAWindow840DpWideIsTwoColumns() {
        assertEquals(Arrangement.TwoColumns, pick(width = 840, fold = null).arrangement)
    }

    @Test
    fun aFlatUprightFoldGivesTwoColumnsUnder600Dp() {
        val fold = FoldLayout.Fold(upright, runsTopToBottom = true, isHalfFolded = false)

        val expected = FoldLayout(Arrangement.TwoColumns, fold, hasRail = false, width = 599.dp)
        assertEquals(expected, pick(width = 599, fold))
    }

    @Test
    fun aHalfFoldedUprightFoldGivesTwoColumns() {
        val fold = FoldLayout.Fold(upright, runsTopToBottom = true, isHalfFolded = true)

        assertEquals(Arrangement.TwoColumns, pick(width = 700, fold).arrangement)
    }

    @Test
    fun aHalfFoldedLevelFoldSplitsAboveAndBelow() {
        val fold = FoldLayout.Fold(level, runsTopToBottom = false, isHalfFolded = true)

        val expected = FoldLayout(Arrangement.SplitAboveAndBelow, fold, hasRail = true, width = 883.dp)
        assertEquals(expected, pick(width = 883, fold))
    }

    @Test
    fun aFlatLevelFoldUnder840DpIsOneColumn() {
        val fold = FoldLayout.Fold(level, runsTopToBottom = false, isHalfFolded = false)

        assertEquals(Arrangement.OneColumn, pick(width = 839, fold).arrangement)
    }

    @Test
    fun aFlatLevelFold840DpWideIsTwoColumns() {
        val fold = FoldLayout.Fold(level, runsTopToBottom = false, isHalfFolded = false)

        assertEquals(Arrangement.TwoColumns, pick(width = 840, fold).arrangement)
    }

    private fun pick(width: Int, fold: FoldLayout.Fold?): FoldLayout =
        FoldLayout.pick(DpSize(width.dp, 883.dp), fold)
}
