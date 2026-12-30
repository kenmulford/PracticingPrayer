package com.multithreadedllc.prayercards.onboarding

import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingStage
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingState

/** The Collections tip waits while the tour's own tip holds the add button it points at. */
internal fun showsCollectionsTip(isDismissed: Boolean, onboarding: OnboardingState, showsRows: Boolean): Boolean =
    !isDismissed && showsRows && !onboarding.showsWelcome && onboarding.activeTip != OnboardingStage.AddCard

/** The button that the tour's add-card tip points at. */
internal enum class AddCardButton { Collections, NewCard }

/**
 * Which button holds the add-card tip, or null for none, so that one shows at most and never in a hidden pane.
 * [isCollectionsHidden] is true where an open card takes Collections out of two panes.
 */
internal fun addCardTipButton(
    onboarding: OnboardingState,
    isCollectionsHidden: Boolean,
    isSelecting: Boolean,
): AddCardButton? = when {
    onboarding.activeTip != OnboardingStage.AddCard -> null
    !isCollectionsHidden -> AddCardButton.Collections
    // A collection page that is selecting has no New Card button.
    isSelecting -> null
    else -> AddCardButton.NewCard
}
