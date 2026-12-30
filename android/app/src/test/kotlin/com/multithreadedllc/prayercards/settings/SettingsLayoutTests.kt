package com.multithreadedllc.prayercards.settings

import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.multithreadedllc.prayercards.FoldLayout
import com.multithreadedllc.prayercards.FoldLayout.Arrangement.OneColumn
import com.multithreadedllc.prayercards.FoldLayout.Arrangement.SplitAboveAndBelow
import com.multithreadedllc.prayercards.FoldLayout.Arrangement.TwoColumns
import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsLayoutTests {
    private fun arrangement(width: Int, fold: FoldLayout.Fold? = null) =
        SettingsLayout.pick(FoldLayout.pick(DpSize(width.dp, 850.dp), fold))

    private fun upright(isHalfFolded: Boolean) = FoldLayout.Fold(
        DpRect(left = 420.dp, top = 0.dp, right = 420.dp, bottom = 850.dp),
        runsTopToBottom = true,
        isHalfFolded = isHalfFolded,
    )

    private fun level(isHalfFolded: Boolean, isSeparating: Boolean = isHalfFolded) = FoldLayout.Fold(
        DpRect(left = 0.dp, top = 425.dp, right = 850.dp, bottom = 425.dp),
        runsTopToBottom = false,
        isHalfFolded = isHalfFolded,
        isSeparating = isSeparating,
    )

    @Test
    fun aWindowWithNoFoldHasOneColumnAtEveryWidth() {
        assertEquals(OneColumn, arrangement(width = 400))
        assertEquals(OneColumn, arrangement(width = 1280))
    }

    @Test
    fun anUprightFoldFromSixHundredDpGivesTwoColumnsFlatOrHalfFolded() {
        assertEquals(TwoColumns, arrangement(width = 600, upright(isHalfFolded = false)))
        assertEquals(TwoColumns, arrangement(width = 850, upright(isHalfFolded = true)))
    }

    @Test
    fun aSeparatingUprightFoldUnderSixHundredDpGivesOneColumn() {
        assertEquals(OneColumn, arrangement(width = 599, upright(isHalfFolded = true)))
    }

    @Test
    fun aLevelFoldSplitsOnlyWhileItSeparatesTheWindow() {
        assertEquals(OneColumn, arrangement(width = 850, level(isHalfFolded = false)))
        assertEquals(SplitAboveAndBelow, arrangement(width = 850, level(isHalfFolded = true)))
        assertEquals(SplitAboveAndBelow, arrangement(width = 400, level(isHalfFolded = false, isSeparating = true)))
    }
}
