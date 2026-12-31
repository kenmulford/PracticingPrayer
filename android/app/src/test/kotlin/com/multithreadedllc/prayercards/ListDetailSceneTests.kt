package com.multithreadedllc.prayercards

import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
class ListDetailSceneTests {
    private val density = Density(2f)

    private fun layout(width: Int, fold: FoldLayout.Fold? = null) =
        FoldLayout.pick(DpSize(width.dp, 850.dp), fold)

    private val level = FoldLayout.Fold(
        DpRect(left = 0.dp, top = 425.dp, right = 850.dp, bottom = 425.dp),
        runsTopToBottom = false,
        isHalfFolded = true,
    )

    private fun assertPartitions(columns: Int, rows: Int, directive: PaneScaffoldDirective) {
        assertEquals(columns, directive.maxHorizontalPartitions)
        assertEquals(rows, directive.maxVerticalPartitions)
        assertEquals(0.dp, directive.horizontalPartitionSpacerSize)
    }

    @Test
    fun oneColumnGivesOnePane() {
        val panes = paneLayout(layout(width = 400), areaHeight = 850.dp, density)

        assertPartitions(columns = 1, rows = 1, panes.directive)
        assertEquals(0.dp, panes.bottomPadding)
    }

    @Test
    fun aWideWindowWithNoFoldGivesTwoPanesSideBySideThatExcludeNothing() {
        val panes = paneLayout(layout(width = 1280), areaHeight = 800.dp, density)

        assertPartitions(columns = 2, rows = 1, panes.directive)
        assertEquals(emptyList<Rect>(), panes.directive.excludedBounds)
        assertEquals(0.dp, panes.bottomPadding)
    }

    @Test
    fun anUprightFoldPartsThePanesAtItsBoundsInPixels() {
        val upright = FoldLayout.Fold(
            DpRect(left = 425.dp, top = 0.dp, right = 425.dp, bottom = 850.dp),
            runsTopToBottom = true,
            isHalfFolded = false,
        )

        val panes = paneLayout(layout(width = 850, upright), areaHeight = 850.dp, density)

        assertPartitions(columns = 2, rows = 1, panes.directive)
        assertEquals(listOf(Rect(850f, 0f, 850f, 1700f)), panes.directive.excludedBounds)
    }

    @Test
    fun aLevelFoldAtTheMiddleStacksThePanesAndGivesTheLowerOneTheRestUnderTheFold() {
        val panes = paneLayout(layout(width = 850, level), areaHeight = 850.dp, density)

        assertPartitions(columns = 1, rows = 2, panes.directive)
        assertEquals(40.dp, panes.directive.verticalPartitionSpacerSize)
        assertEquals(405.dp, panes.directive.defaultPanePreferredHeight)
        assertEquals(0.dp, panes.bottomPadding)
    }

    @Test
    fun aLevelFoldAboveTheMiddlePadsTheBottomUntilTheFoldIsCentered() {
        val panes = paneLayout(layout(width = 850, level), areaHeight = 1000.dp, density)

        assertEquals(150.dp, panes.bottomPadding)
        assertEquals(405.dp, panes.directive.defaultPanePreferredHeight)
    }

    @Test
    fun aLevelFoldBelowTheMiddleKeepsTheLowerPaneUnderTheFold() {
        val panes = paneLayout(layout(width = 850, level), areaHeight = 800.dp, density)

        assertEquals(0.dp, panes.bottomPadding)
        assertEquals(355.dp, panes.directive.defaultPanePreferredHeight)
    }
}
