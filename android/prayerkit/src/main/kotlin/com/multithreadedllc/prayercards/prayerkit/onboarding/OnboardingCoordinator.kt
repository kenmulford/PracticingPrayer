package com.multithreadedllc.prayercards.prayerkit.onboarding

import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class OnboardingStage {
    Welcome, AddCard, AddPrayer, PrayerTime, Complete;

    val persistedStep: String
        get() = when (this) {
            Welcome -> "Welcome"
            AddCard -> "CreateCard"
            AddPrayer -> "AddRequest"
            PrayerTime -> "PrayerTimeHighlight"
            Complete -> "Complete"
        }

    val next: OnboardingStage
        get() = when (this) {
            Welcome -> AddCard
            AddCard -> AddPrayer
            AddPrayer -> PrayerTime
            PrayerTime, Complete -> Complete
        }

    companion object {
        // Legacy 1.7.2 steps (PrayerTime, ShareIntro, ...) and unknown values fall to the nearest live stage.
        fun from(step: String, isComplete: Boolean): OnboardingStage {
            if (isComplete) return Complete
            return when (step) {
                "Complete" -> Complete
                "CreateCard", "NameCard" -> AddCard
                "AddRequest", "NameRequest" -> AddPrayer
                "None", "Welcome" -> Welcome
                else -> PrayerTime
            }
        }
    }
}

data class OnboardingState(val stage: OnboardingStage, val isDeepLinkSession: Boolean) {
    val showsWelcome: Boolean
        get() = stage == OnboardingStage.Welcome && !isDeepLinkSession

    val activeTip: OnboardingStage?
        get() = when (stage) {
            OnboardingStage.AddCard, OnboardingStage.AddPrayer, OnboardingStage.PrayerTime ->
                stage.takeUnless { isDeepLinkSession }
            OnboardingStage.Welcome, OnboardingStage.Complete -> null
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
            OnboardingStage.Complete
        } else {
            OnboardingStage.from(preferences.onboardingStep, preferences.onboardingComplete).also {
                if (it != OnboardingStage.Complete) preferences.onboardingStep = it.persistedStep
            }
        }
        mutableState = MutableStateFlow(OnboardingState(initial, isDeepLinkSession = false))
        state = mutableState.asStateFlow()
    }

    fun getStarted() = advance(OnboardingStage.Welcome)

    fun skip() = set(OnboardingStage.Complete)

    fun advance(from: OnboardingStage) {
        if (stage != from) return
        set(from.next)
    }

    fun replay() {
        preferences.onboardingComplete = false
        set(OnboardingStage.Welcome)
        // Asking for the tour outranks a share link's hold on it.
        mutableState.update { it.copy(isDeepLinkSession = false) }
    }

    fun markDeepLinkSession() = mutableState.update { it.copy(isDeepLinkSession = true) }

    private fun set(stage: OnboardingStage) {
        mutableState.update { it.copy(stage = stage) }
        preferences.onboardingStep = stage.persistedStep
        if (stage == OnboardingStage.Complete) preferences.onboardingComplete = true
    }
}
