package com.multithreadedllc.prayercards.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.movableContentWithReceiverOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import com.multithreadedllc.prayercards.ui.theme.FormFactorPreviews
import com.multithreadedllc.prayercards.ui.theme.PreviewPage

// What Material's top bar lays around its title, which it does not publish.
private val BarButtonWidth = 48.dp
private val BarPadding = 4.dp
private val TitleInset = 12.dp

private val MediumTitleEndMargin = 16.dp
private val MediumTitleBottomPadding = 24.dp

private val LeadingGap = 8.dp

/** What a [WrappingTopBar] draws before its title, [width] wide. */
internal class TitleLeading(val width: Dp, val content: @Composable () -> Unit)

/**
 * A top bar that shows all of [title]. A title that fits on one line stays between [navigationIcon] and
 * [actions], and a longer one takes its own line under them and wraps. Where the bar would pass half the
 * window, the title scrolls inside it, so that the page keeps the other half. [actions] holds [actionCount]
 * icon buttons, whose width is taken from the title's line. [titleLeading] stands at the start of the title's
 * first line, and its width is taken from that line too.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WrappingTopBar(
    title: String,
    actionCount: Int,
    modifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    navigationIcon: (@Composable () -> Unit)? = null,
    titleLeading: TitleLeading? = null,
    colors: TopAppBarColors = TopAppBarDefaults.topAppBarColors(),
    actions: @Composable RowScope.() -> Unit = {},
) {
    val insets = TopAppBarDefaults.windowInsets
    val typography = MaterialTheme.typography
    val measurer = rememberTextMeasurer()
    val currentIcon by rememberUpdatedState(navigationIcon)
    val currentActions by rememberUpdatedState(actions)
    // Moved and not remade when the title changes bars, so that an open menu and a focused button stay.
    val icon = remember { movableContentOf { currentIcon?.invoke() } }
    val buttons = remember { movableContentWithReceiverOf<RowScope> { currentActions() } }

    BoxWithConstraints(
        modifier
            .background(colors.containerColor)
            // Here and not in the bar, so that the width below is the width that the bar lays out in.
            .windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal)),
    ) {
        val barInsets = insets.only(WindowInsetsSides.Top)
        val density = LocalDensity.current
        // Each part is rounded to pixels as Material rounds it, so that a title that passes here does not wrap there.
        val padding = with(density) { BarPadding.roundToPx() }
        val button = with(density) { BarButtonWidth.roundToPx() }
        val navigation = padding + if (navigationIcon != null) button else 0
        val start = maxOf(with(density) { TitleInset.roundToPx() }, navigation)
        val leading = titleLeading?.let { with(density) { it.width.roundToPx() + LeadingGap.roundToPx() } } ?: 0
        val room = constraints.maxWidth - start - (padding + button * actionCount) - padding * 2 - leading
        val line = measurer.measure(
            title,
            typography.titleLarge,
            constraints = Constraints(maxWidth = room.coerceAtLeast(0)),
        )

        if (line.lineCount == 1) {
            TopAppBar(
                title = { BarTitle(title, titleLeading, titleModifier) },
                navigationIcon = icon,
                actions = buttons,
                expandedHeight = max(TopAppBarDefaults.TopAppBarExpandedHeight, with(density) { line.size.height.toDp() }),
                windowInsets = barInsets,
                colors = colors,
            )
        } else {
            // Material draws this bar's open title in headline small, and the design has headline medium.
            val style = typography.headlineMedium
            val wide = constraints.maxWidth - padding * 4 - with(density) { MediumTitleEndMargin.roundToPx() } - leading
            val height = measurer
                .measure(title, style, constraints = Constraints(maxWidth = wide.coerceAtLeast(0)))
                .size.height
            val besideTitle = TopAppBarDefaults.MediumAppBarCollapsedHeight + MediumTitleBottomPadding
            // Never less than one line, which a very short window would leave no room for.
            val cap = if (constraints.hasBoundedHeight) {
                val chrome = insets.getTop(density) + with(density) { besideTitle.roundToPx() }
                maxOf(constraints.maxHeight / 2 - chrome, with(density) { style.lineHeight.roundToPx() })
            } else {
                height
            }
            val shownHeight = with(density) { minOf(height, cap).toDp() }

            MaterialTheme(typography = typography.copy(headlineSmall = style)) {
                MediumTopAppBar(
                    title = {
                        // Material composes the title a second time in the top row, which it keeps unseen and
                        // grows to the title's height. That copy is one line, so that the bar is no taller.
                        if (LocalTextStyle.current.fontSize == typography.titleLarge.fontSize) {
                            Text(title, maxLines = 1)
                        } else {
                            val scroll = rememberScrollState()
                            Box(if (height > cap) Modifier.height(shownHeight).verticalScroll(scroll) else Modifier) {
                                BarTitle(title, titleLeading, titleModifier, Modifier.padding(end = MediumTitleEndMargin))
                            }
                        }
                    },
                    navigationIcon = icon,
                    actions = buttons,
                    expandedHeight = besideTitle + shownHeight,
                    windowInsets = barInsets,
                    colors = colors,
                )
            }
        }
    }
}

/** [title] after [leading], which keeps to the middle of the first line while the title wraps. */
@Composable
private fun BarTitle(
    title: String,
    leading: TitleLeading?,
    titleModifier: Modifier,
    modifier: Modifier = Modifier,
) {
    if (leading == null) {
        Text(title, titleModifier.then(modifier))
        return
    }
    val line = with(LocalDensity.current) { LocalTextStyle.current.lineHeight.toDp() }
    Row(modifier) {
        Box(Modifier.size(leading.width, line), contentAlignment = Alignment.Center) { leading.content() }
        Spacer(Modifier.width(LeadingGap))
        Text(title, titleModifier)
    }
}

@FormFactorPreviews
@Composable
private fun WrappingTopBarPreview() = PreviewPage {
    WrappingTopBar("Church", actionCount = 2)
    WrappingTopBar(
        "A collection with a name long enough to take a line of its own under the buttons of the bar",
        actionCount = 2,
    )
}
