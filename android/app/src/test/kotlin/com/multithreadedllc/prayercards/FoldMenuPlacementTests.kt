package com.multithreadedllc.prayercards

import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class FoldMenuPlacementTests {
    @Test
    fun anUprightFoldGivesTheSideThatHoldsTheMiddleOfTheControl() {
        assertEquals(DpRect(0.dp, 24.dp, 405.dp, 858.dp), foldSide(SAFE, UPRIGHT, control(100, 100)))
        assertEquals(DpRect(445.dp, 24.dp, 850.dp, 858.dp), foldSide(SAFE, UPRIGHT, control(700, 100)))
    }

    @Test
    fun aLevelFoldGivesTheSideThatHoldsTheMiddleOfTheControl() {
        assertEquals(DpRect(0.dp, 24.dp, 850.dp, 421.dp), foldSide(SAFE, LEVEL, control(100, 100)))
        assertEquals(DpRect(0.dp, 461.dp, 850.dp, 858.dp), foldSide(SAFE, LEVEL, control(100, 700)))
    }

    @Test
    fun aHingeWiderThanTheClearanceEndsTheSideAtItsOwnEdge() {
        val hinge = FoldLayout.Fold(DpRect(395.dp, 0.dp, 455.dp, 882.dp), runsTopToBottom = true, isHalfFolded = true)

        assertEquals(395.dp, foldSide(SAFE, hinge, control(100, 100)).right)
        assertEquals(455.dp, foldSide(SAFE, hinge, control(700, 100)).left)
    }

    @Test
    fun aMenuOpensAtTheStartOfItsControlAndBelowIt() {
        assertEquals(IntOffset(100, 150), place(IntRect(100, 100, 150, 150)))
    }

    @Test
    fun aMenuWithNoRoomBeforeTheEndOfTheSideEndsAtItsControlsEnd() {
        assertEquals(IntOffset(190, 150), place(IntRect(340, 100, 390, 150)))
    }

    @Test
    fun aMenuWithNoRoomBelowOpensAbove() {
        assertEquals(IntOffset(100, 450), place(IntRect(100, 750, 150, 800)))
    }

    @Test
    fun aMenuWithNoRoomBelowOrAboveCoversItsControl() {
        assertEquals(IntOffset(100, 230), place(IntRect(100, 430, 150, 470), menu = IntSize(200, 400), side = SHORT))
    }

    @Test
    fun aMenuThatIsAlignedAtNeitherEndGoesToTheEdgeOfTheSide() {
        assertEquals(IntOffset(0, 150), place(IntRect(150, 100, 200, 150), menu = IntSize(350, 300)))
    }

    @Test
    fun aMenuAsLargeAsTheSideFillsIt() {
        assertEquals(IntOffset(0, 0), place(IntRect(100, 380, 150, 420), menu = IntSize(400, 850)))
    }

    @Test
    fun aMenuAlignedAtItsEndEndsAtItsControlsEnd() {
        assertEquals(IntOffset(110, 150), place(IntRect(260, 100, 310, 150), alignsEnd = true))
    }

    @Test
    fun rightToLeftOpensAtTheRightEdgeOfTheControl() {
        assertEquals(IntOffset(60, 150), place(IntRect(210, 100, 260, 150), direction = LayoutDirection.Rtl))
    }

    @Test
    fun theOffsetIsCountedFromTheStartAndTheBottomOfTheControl() {
        val anchor = IntRect(340, 100, 390, 150)
        val menu = IntSize(200, 300)

        assertEquals(
            IntOffset(-150, 0),
            menuOffset(IntOffset(190, 150), anchor, menu, LayoutDirection.Ltr),
        )
        assertEquals(
            IntOffset(0, -400),
            menuOffset(IntOffset(190, -250), anchor, menu, LayoutDirection.Rtl),
        )
    }

    private fun control(x: Int, y: Int) = DpRect(x.dp, y.dp, (x + 50).dp, (y + 50).dp)

    private fun place(
        anchor: IntRect,
        menu: IntSize = IntSize(200, 300),
        side: IntRect = TALL,
        direction: LayoutDirection = LayoutDirection.Ltr,
        alignsEnd: Boolean = false,
    ) = menuPositionInSide(side, anchor, menu, direction, alignsEnd)

    private companion object {
        val SAFE = DpRect(0.dp, 24.dp, 850.dp, 858.dp)
        val UPRIGHT =
            FoldLayout.Fold(DpRect(425.dp, 0.dp, 425.dp, 882.dp), runsTopToBottom = true, isHalfFolded = true)
        val LEVEL = FoldLayout.Fold(DpRect(0.dp, 441.dp, 850.dp, 441.dp), runsTopToBottom = false, isHalfFolded = true)
        val TALL = IntRect(0, 0, 400, 850)
        val SHORT = IntRect(0, 200, 400, 650)
    }
}
