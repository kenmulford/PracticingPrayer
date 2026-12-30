package com.multithreadedllc.prayercards.onboarding

import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingStage
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingState

/** The Collections tip waits while the tour's own tip holds the add button it points at. */
internal fun showsCollectionsTip(isDismissed: Boolean, onboarding: OnboardingState, showsRows: Boolean): Boolean =
    !isDismissed && showsRows && !onboarding.showsWelcome && onboarding.activeTip != OnboardingStage.AddCard
