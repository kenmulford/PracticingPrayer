package com.multithreadedllc.prayercards.prayerkit.onboarding

import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class OnboardingStage {
    welcome, addCard, addPrayer, prayerTime, complete;

    val persistedStep: String
        get() = when (this) {
            welcome -> "Welcome"
            addCard -> "CreateCard"
            addPrayer -> "AddRequest"
            prayerTime -> "PrayerTimeHighlight"
            complete -> "Complete"
        }

    val next: OnboardingStage
        get() = when (this) {
            welcome -> addCard
            addCard -> addPrayer
            addPrayer -> prayerTime
            prayerTime, complete -> complete
        }

    companion object {
        // Legacy 1.7.2 steps (PrayerTime, ShareIntro, ...) and unknown values fall to the nearest live stage.
        fun from(step: String, isComplete: Boolean): OnboardingStage {
            if (isComplete) return complete
            return when (step) {
                "Complete" -> complete
                "CreateCard", "NameCard" -> addCard
                "AddRequest", "NameRequest" -> addPrayer
                "None", "Welcome" -> welcome
                else -> prayerTime
            }
        }
    }
}

data class OnboardingState(val stage: OnboardingStage, val isDeepLinkSession: Boolean) {
    val showsWelcome: Boolean
        get() = stage == OnboardingStage.welcome && !isDeepLinkSession

    val activeTip: OnboardingStage?
        get() = when (stage) {
            OnboardingStage.addCard, OnboardingStage.addPrayer, OnboardingStage.prayerTime ->
                stage.takeUnless { isDeepLinkSession }
            OnboardingStage.welcome, OnboardingStage.complete -> null
        }
}

/** The first-run tour, ported from the iOS OnboardingCoordinator. Call it on the main thread. */
class OnboardingCoordinator(
    private val preferences: AppPreferences,
    isSuppressed: Boolean = false,
) {
    private val mutableState: MutableStateFlow<OnboardingState>
    val state: StateFlow<OnboardingState>

    val stage: OnboardingStage get() = state.value.stage

    /** A share link opened the app; the welcome and tour stay out of the way without touching saved progress. */
    val isDeepLinkSession: Boolean get() = state.value.isDeepLinkSession

    val showsWelcome: Boolean get() = state.value.showsWelcome

    init {
        val initial = if (isSuppressed) {
            OnboardingStage.complete
        } else {
            OnboardingStage.from(preferences.onboardingStep, preferences.onboardingComplete).also {
                if (it != OnboardingStage.complete) preferences.onboardingStep = it.persistedStep
            }
        }
        mutableState = MutableStateFlow(OnboardingState(initial, isDeepLinkSession = false))
        state = mutableState.asStateFlow()
    }

    fun getStarted() = advance(OnboardingStage.welcome)

    fun skip() = set(OnboardingStage.complete)

    fun advance(from: OnboardingStage) {
        if (stage != from) return
        set(from.next)
    }

    fun replay() {
        preferences.onboardingComplete = false
        set(OnboardingStage.welcome)
    }

    fun markDeepLinkSession() = mutableState.update { it.copy(isDeepLinkSession = true) }

    private fun set(stage: OnboardingStage) {
        mutableState.update { it.copy(stage = stage) }
        preferences.onboardingStep = stage.persistedStep
        if (stage == OnboardingStage.complete) preferences.onboardingComplete = true
    }
}
