package com.multithreadedllc.prayercards.settings

import androidx.compose.runtime.Composable
import com.multithreadedllc.prayercards.DetailPaneContent
import com.multithreadedllc.prayercards.FoldLayout
import com.multithreadedllc.prayercards.ListPaneContent
import com.multithreadedllc.prayercards.OnePaneColumn
import com.multithreadedllc.prayercards.isInTwoPanes

/** How Settings arranges its list and page. A fold divides it, and the window's width alone never does. */
internal object SettingsLayout {
    fun pick(layout: FoldLayout): FoldLayout.Arrangement {
        val fold = layout.fold ?: return FoldLayout.Arrangement.OneColumn
        return when {
            // A window with no rail is too narrow for two panes.
            fold.runsTopToBottom && layout.hasRail -> FoldLayout.Arrangement.TwoColumns
            !fold.runsTopToBottom && fold.isSeparating -> FoldLayout.Arrangement.SplitAboveAndBelow
            else -> FoldLayout.Arrangement.OneColumn
        }
    }
}

/** A Settings screen: the list or one of its pages, as one of two panes or as the only one. */
@Composable
internal fun SettingsPane(isList: Boolean, inPane: Boolean = isInTwoPanes(), content: @Composable () -> Unit) {
    // One tree in every posture, so that a fold keeps each screen's scroll position and typed text.
    OnePaneColumn(isPane = inPane) {
        if (isList) {
            // The list raises no message, so of two panes only the page's draws the queue's.
            ListPaneContent(showsSnackbar = !inPane, content = content)
        } else {
            DetailPaneContent(showsSnackbar = true, content = content)
        }
    }
}
