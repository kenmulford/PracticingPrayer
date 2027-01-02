package com.multithreadedllc.prayercards.onboarding

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupPositionProvider
import org.junit.Assert.assertEquals
import org.junit.Test

private const val SPACING = 4
private const val STATUS_BAR = 50
private const val PREFERRED_X = 60

class TourTooltipPositionTests {
    private val tip = IntSize(200, 100)

    // Its y is not one that any case expects, because only its x is used.
    private val material = object : PopupPositionProvider {
        override fun calculatePosition(
            anchorBounds: IntRect,
            windowSize: IntSize,
            layoutDirection: LayoutDirection,
            popupContentSize: IntSize,
        ) = IntOffset(PREFERRED_X, -1_000)
    }

    private fun position(anchor: IntRect, windowHeight: Int = 800, statusBar: Int = STATUS_BAR) =
        InWindowPositionProvider(material, SPACING, statusBar)
            .calculatePosition(anchor, IntSize(400, windowHeight), LayoutDirection.Ltr, tip)

    @Test
    fun aTipWithRoomAboveGoesAbove() {
        assertEquals(IntOffset(PREFERRED_X, 296), position(IntRect(100, 400, 200, 450)))
    }

    @Test
    fun aTipThatFitsWholeUnderTheStatusBarGoesAbove() {
        assertEquals(IntOffset(PREFERRED_X, STATUS_BAR), position(IntRect(100, 154, 200, 204)))
    }

    @Test
    fun aTipWithRoomAboveOnlyUnderTheStatusBarGoesBelow() {
        assertEquals(IntOffset(PREFERRED_X, 207), position(IntRect(100, 153, 200, 203)))
        assertEquals(IntOffset(PREFERRED_X, 174), position(IntRect(100, 120, 200, 170)))
    }

    @Test
    fun aTipWithNoRoomAboveTheWindowGoesBelow() {
        assertEquals(IntOffset(PREFERRED_X, 114), position(IntRect(100, 60, 200, 110)))
    }

    @Test
    fun aTipWithNoRoomAboveOrBelowGoesBeforeItsAnchor() {
        assertEquals(IntOffset(46, 100), position(IntRect(250, 80, 350, 130), windowHeight = 200))
    }

    @Test
    fun aTipWithNoRoomBeforeItsAnchorGoesAfterIt() {
        assertEquals(IntOffset(124, 100), position(IntRect(20, 80, 120, 130), windowHeight = 200))
    }

    @Test
    fun aTipBesideItsAnchorStaysUnderTheStatusBar() {
        assertEquals(IntOffset(46, STATUS_BAR), position(IntRect(250, 80, 350, 130), windowHeight = 140))
    }

    @Test
    fun aTipWithNoRoomAnywhereStaysInTheWindowUnderTheStatusBar() {
        val wide = IntRect(50, 80, 350, 130)

        assertEquals(IntOffset(PREFERRED_X, 100), position(wide, windowHeight = 200))
        assertEquals(IntOffset(PREFERRED_X, STATUS_BAR), position(wide, windowHeight = 140))
        assertEquals(IntOffset(PREFERRED_X, STATUS_BAR), position(wide, windowHeight = 90))
    }

    @Test
    fun withNoStatusBarATipKeepsTheRoomUpToTheWindowsTop() {
        assertEquals(IntOffset(PREFERRED_X, 16), position(IntRect(100, 120, 200, 170), statusBar = 0))
        assertEquals(IntOffset(PREFERRED_X, 0), position(IntRect(100, 104, 200, 154), statusBar = 0))
        assertEquals(IntOffset(PREFERRED_X, 157), position(IntRect(100, 103, 200, 153), statusBar = 0))
        assertEquals(
            IntOffset(PREFERRED_X, 0),
            position(IntRect(50, 40, 350, 90), windowHeight = 90, statusBar = 0),
        )
    }
}
