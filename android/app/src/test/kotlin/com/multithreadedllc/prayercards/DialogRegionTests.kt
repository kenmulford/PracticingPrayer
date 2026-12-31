package com.multithreadedllc.prayercards

import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class DialogRegionTests {
    @Test
    fun withNoFoldItIsTheWindowLessItsEdges() {
        for (isCentered in listOf(true, false)) {
            val region = pick(fold = null, isCentered = isCentered)

            assertEquals(DpRect(0.dp, 0.dp, 850.dp, 882.dp), region.paint)
            assertEquals(DpRect(0.dp, 24.dp, 850.dp, 858.dp), region.content)
        }
    }

    @Test
    fun aFlatUprightFoldPutsACenteredDialogInTheHalfAtTheEnd() {
        val region = pick(fold = upright(halfFolded = false), isCentered = true)

        assertEquals(DpRect(445.dp, 24.dp, 850.dp, 858.dp), region.content)
    }

    @Test
    fun aFlatUprightFoldLeavesAFullScreenFormAlone() {
        val region = pick(fold = upright(halfFolded = false), isCentered = false)

        assertEquals(DpRect(0.dp, 24.dp, 850.dp, 858.dp), region.content)
        assertEquals(DpRect(0.dp, 0.dp, 850.dp, 882.dp), region.paint)
    }

    @Test
    fun aHalfFoldedUprightFoldPutsBothFormsInTheHalfAtTheEnd() {
        for (isCentered in listOf(true, false)) {
            val region = pick(fold = upright(halfFolded = true), isCentered = isCentered)

            assertEquals(DpRect(425.dp, 0.dp, 850.dp, 882.dp), region.paint)
            assertEquals(DpRect(445.dp, 24.dp, 850.dp, 858.dp), region.content)
        }
    }

    @Test
    fun aHingeWiderThanTheClearanceEndsTheHalfAtItsOwnEdge() {
        val hinge = FoldLayout.Fold(DpRect(395.dp, 0.dp, 455.dp, 882.dp), runsTopToBottom = true, isHalfFolded = true)

        assertEquals(455.dp, pick(fold = hinge, isCentered = true).content.left)
    }

    @Test
    fun aFlatLevelFoldChangesNothing() {
        for (isCentered in listOf(true, false)) {
            val region = pick(fold = level(halfFolded = false), isCentered = isCentered)

            assertEquals(pick(fold = null, isCentered = isCentered), region)
        }
    }

    @Test
    fun aHalfFoldedLevelFoldPutsBothFormsAboveIt() {
        for (isCentered in listOf(true, false)) {
            val region = pick(fold = level(halfFolded = true), isCentered = isCentered)

            assertEquals(DpRect(0.dp, 0.dp, 850.dp, 441.dp), region.paint)
            assertEquals(DpRect(0.dp, 24.dp, 850.dp, 421.dp), region.content)
        }
    }

    @Test
    fun theKeyboardEndsTheContentAndNotWhatIsPainted() {
        val region = pick(fold = null, isCentered = true, edges = EDGES.copy(bottom = 300.dp))

        assertEquals(582.dp, region.content.bottom)
        assertEquals(882.dp, region.paint.bottom)
    }

    @Test
    fun theKeyboardBelowALevelFoldLeavesTheHalfAboveIt() {
        val region = pick(fold = level(halfFolded = true), isCentered = true, edges = EDGES.copy(bottom = 300.dp))

        assertEquals(421.dp, region.content.bottom)
    }

    @Test
    fun rightToLeftPutsTheHalfAtTheEndOnTheLeft() {
        val region = DialogRegion.pick(WINDOW, EDGES, upright(halfFolded = true), isCentered = false, isRightToLeft = true)

        assertEquals(DpRect(0.dp, 0.dp, 425.dp, 882.dp), region.paint)
        assertEquals(DpRect(0.dp, 24.dp, 405.dp, 858.dp), region.content)
    }

    private fun pick(fold: FoldLayout.Fold?, isCentered: Boolean, edges: WindowEdges = EDGES) =
        DialogRegion.pick(WINDOW, edges, fold, isCentered)

    private fun upright(halfFolded: Boolean) =
        FoldLayout.Fold(DpRect(425.dp, 0.dp, 425.dp, 882.dp), runsTopToBottom = true, isHalfFolded = halfFolded)

    private fun level(halfFolded: Boolean) =
        FoldLayout.Fold(DpRect(0.dp, 441.dp, 850.dp, 441.dp), runsTopToBottom = false, isHalfFolded = halfFolded)

    private companion object {
        val WINDOW = DpSize(850.dp, 882.dp)
        val EDGES = WindowEdges(top = 24.dp, bottom = 24.dp)
    }
}
