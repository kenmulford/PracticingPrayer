package com.multithreadedllc.prayercards.onboarding

import androidx.lifecycle.SavedStateHandle
import com.multithreadedllc.prayercards.cards.CardsViewModel
import com.multithreadedllc.prayercards.cards.MemoryKeyValueStore
import com.multithreadedllc.prayercards.confidential.ConfidentialSession
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.prayerkit.cards.CardList
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingCoordinator
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingStage
import com.multithreadedllc.prayercards.prayerkit.onboarding.OnboardingState
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val STEP = "OnboardingStep"
private const val COMPLETE = "OnboardingComplete"
private const val BANNER = "CollectionsBannerDismissed"

@OptIn(ExperimentalCoroutinesApi::class)
class TipVisibilityTests {
    private val main = StandardTestDispatcher()
    private val settings = MemoryKeyValueStore()
    private val preferences = AppPreferences(settings)

    @Before
    fun setMain() = Dispatchers.setMain(main)

    @After
    fun resetMain() = Dispatchers.resetMain()

    private fun cards() = CardsViewModel(
        savedState = SavedStateHandle(),
        readCards = { _, _ -> CardList(emptyList(), totalMatchCount = 0) },
        readTags = { emptyList() },
        preferences = preferences,
        session = ConfidentialSession({ DeviceOwnerAuthOutcome.Success }, CoroutineScope(main), announce = {}),
        ioDispatcher = main,
    )

    private fun state(stage: OnboardingStage, isDeepLinkSession: Boolean = false) =
        OnboardingState(stage, isDeepLinkSession)

    private fun showsCollections(state: OnboardingState, isDismissed: Boolean = false, showsRows: Boolean = true) =
        showsCollectionsTip(isDismissed, state, showsRows)

    @Test
    fun eachStageShowsItsTourTipAndTheCollectionsTipWaitsForTheAddButton() {
        val shown = OnboardingStage.entries.associateWith {
            state(it).activeTip to showsCollections(state(it))
        }

        assertEquals(
            mapOf(
                OnboardingStage.Welcome to (null to false),
                OnboardingStage.AddCard to (OnboardingStage.AddCard to false),
                OnboardingStage.AddPrayer to (OnboardingStage.AddPrayer to true),
                OnboardingStage.PrayerTime to (OnboardingStage.PrayerTime to true),
                OnboardingStage.Complete to (null to true),
            ),
            shown,
        )
    }

    @Test
    fun aDismissedCollectionsTipShowsAtNoStage() {
        OnboardingStage.entries.forEach {
            assertFalse(it.name, showsCollections(state(it), isDismissed = true))
        }
    }

    @Test
    fun theCollectionsTipNeedsRowsOnTheScreen() {
        OnboardingStage.entries.forEach {
            assertFalse(it.name, showsCollections(state(it), showsRows = false))
        }
    }

    @Test
    fun aShareLinkHoldsBackTheTourTipsAlone() {
        OnboardingStage.entries.forEach {
            val state = state(it, isDeepLinkSession = true)

            assertNull(it.name, state.activeTip)
            assertTrue(it.name, showsCollections(state))
        }
    }

    private fun addCardButton(
        stage: OnboardingStage,
        isCollectionsHidden: Boolean = false,
        isSelecting: Boolean = false,
    ) = addCardTipButton(state(stage), isCollectionsHidden, isSelecting)

    @Test
    fun theAddCardTipIsOnCollectionsUntilAnOpenCardHidesItAndThenOnNewCard() {
        assertEquals(AddCardButton.Collections, addCardButton(OnboardingStage.AddCard))
        assertEquals(AddCardButton.Collections, addCardButton(OnboardingStage.AddCard, isSelecting = true))
        assertEquals(AddCardButton.NewCard, addCardButton(OnboardingStage.AddCard, isCollectionsHidden = true))
    }

    @Test
    fun noButtonHoldsTheAddCardTipOutsideItsStageOrWhileSelectionTakesNewCard() {
        assertNull(addCardButton(OnboardingStage.AddCard, isCollectionsHidden = true, isSelecting = true))
        OnboardingStage.entries.filter { it != OnboardingStage.AddCard }.forEach {
            assertNull(it.name, addCardButton(it))
            assertNull(it.name, addCardButton(it, isCollectionsHidden = true))
        }
    }

    @Test
    fun closingEachTourTipMovesToTheNextStageAndTheThirdCompletes() {
        settings.putString(STEP, "CreateCard")
        val onboarding = OnboardingCoordinator(preferences)

        onboarding.advance(OnboardingStage.AddCard)
        assertEquals(OnboardingStage.AddPrayer, onboarding.state.value.activeTip)
        assertEquals("AddRequest", settings.values[STEP])

        onboarding.advance(OnboardingStage.AddPrayer)
        assertEquals(OnboardingStage.PrayerTime, onboarding.state.value.activeTip)
        assertEquals("PrayerTimeHighlight", settings.values[STEP])

        onboarding.advance(OnboardingStage.PrayerTime)
        assertNull(onboarding.state.value.activeTip)
        assertEquals("Complete", settings.values[STEP])
        assertEquals(true, settings.values[COMPLETE])
    }

    @Test
    fun closingTheCollectionsTipStoresItForGood() {
        val model = cards()
        assertFalse(model.state.value.isCollectionsTipDismissed)

        model.dismissCollectionsTip()

        assertTrue(model.state.value.isCollectionsTipDismissed)
        assertEquals(true, settings.values[BANNER])
        assertTrue(cards().state.value.isCollectionsTipDismissed)

        OnboardingCoordinator(preferences).replay()
        assertTrue(cards().state.value.isCollectionsTipDismissed)
    }

    @Test
    fun aDismissalFromAnEarlierVersionHoldsFromTheFirstState() {
        settings.putBoolean(BANNER, true)

        assertTrue(cards().state.value.isCollectionsTipDismissed)
    }
}
