package com.multithreadedllc.prayercards.prayerkit.onboarding

import com.multithreadedllc.prayercards.prayerkit.MapStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingCoordinatorTests {
    private val store = MapStore()

    // Seeds the map itself, so that `writtenKeys` holds only what the coordinator wrote.
    private fun make(step: String? = null, complete: Boolean? = null, suppressed: Boolean = false): OnboardingCoordinator {
        store.values.clear()
        store.writtenKeys.clear()
        step?.let { store.values["OnboardingStep"] = it }
        complete?.let { store.values["OnboardingComplete"] = it }
        return OnboardingCoordinator(AppPreferences(store), isSuppressed = suppressed)
    }

    private fun assertStage(
        coordinator: OnboardingCoordinator,
        stage: OnboardingStage,
        storedStep: String,
        activeTip: OnboardingStage?,
    ) {
        assertEquals(stage, coordinator.stage)
        assertEquals(stage, coordinator.state.value.stage)
        assertEquals(activeTip, coordinator.state.value.activeTip)
        assertEquals(storedStep, store.values["OnboardingStep"])
    }

    private fun assertShowsNothing(coordinator: OnboardingCoordinator) {
        assertEquals(OnboardingStage.complete, coordinator.stage)
        assertFalse(coordinator.showsWelcome)
        assertNull(coordinator.state.value.activeTip)
        assertEquals(emptyList<String>(), store.writtenKeys)
    }

    @Test
    fun firstLaunchStartsAtWelcome() {
        val coordinator = make()
        assertStage(coordinator, OnboardingStage.welcome, "Welcome", activeTip = null)
        assertTrue(coordinator.showsWelcome)
        assertEquals(mapOf<String, Any>("OnboardingStep" to "Welcome"), store.values)
    }

    @Test
    fun legacyStepsReadAsPrayerTime() {
        for (legacy in listOf("PrayerTime", "PrayerTimeActive", "ShareIntro", "SharePrayer")) {
            assertStage(make(step = legacy), OnboardingStage.prayerTime, "PrayerTimeHighlight", OnboardingStage.prayerTime)
        }
    }

    @Test
    fun nameStepsResume() {
        assertStage(make(step = "NameCard"), OnboardingStage.addCard, "CreateCard", OnboardingStage.addCard)
        assertStage(make(step = "NameRequest"), OnboardingStage.addPrayer, "AddRequest", OnboardingStage.addPrayer)
    }

    @Test
    fun everyOtherUnfinishedStepResumesAndStoresItsStage() {
        val welcome = Triple(OnboardingStage.welcome, "Welcome", null)
        val addCard = Triple(OnboardingStage.addCard, "CreateCard", OnboardingStage.addCard)
        val addPrayer = Triple(OnboardingStage.addPrayer, "AddRequest", OnboardingStage.addPrayer)
        val prayerTime = Triple(OnboardingStage.prayerTime, "PrayerTimeHighlight", OnboardingStage.prayerTime)
        val expected = mapOf(
            "None" to welcome,
            "Welcome" to welcome,
            "CreateCard" to addCard,
            "AddRequest" to addPrayer,
            "PrayerTimeHighlight" to prayerTime,
            "SomethingElse" to prayerTime,
            "welcome" to prayerTime,
            "" to prayerTime,
        )
        for ((step, result) in expected) {
            val (stage, storedStep, activeTip) = result
            assertStage(make(step = step, complete = false), stage, storedStep, activeTip)
        }
    }

    @Test
    fun completeShowsNothing() {
        val finished = listOf("AddRequest" to true, "Welcome" to true, null to true, "Complete" to false, "Complete" to null)
        for ((step, complete) in finished) {
            assertShowsNothing(make(step = step, complete = complete))
        }
    }

    @Test
    fun suppressedWritesNothing() {
        for (step in listOf(null, "Welcome", "CreateCard", "Complete")) {
            assertShowsNothing(make(step = step, suppressed = true))
        }
    }

    @Test
    fun tourAdvancesInOrder() {
        val coordinator = make()
        coordinator.getStarted()
        assertStage(coordinator, OnboardingStage.addCard, "CreateCard", OnboardingStage.addCard)
        coordinator.advance(OnboardingStage.addCard)
        assertStage(coordinator, OnboardingStage.addPrayer, "AddRequest", OnboardingStage.addPrayer)
        coordinator.advance(OnboardingStage.addPrayer)
        assertStage(coordinator, OnboardingStage.prayerTime, "PrayerTimeHighlight", OnboardingStage.prayerTime)
        assertNull(store.values["OnboardingComplete"])
        coordinator.advance(OnboardingStage.prayerTime)
        assertStage(coordinator, OnboardingStage.complete, "Complete", activeTip = null)
        assertEquals(true, store.values["OnboardingComplete"])
    }

    @Test
    fun staleAdvanceIsNoOp() {
        val coordinator = make(step = "AddRequest")
        store.writtenKeys.clear()
        coordinator.advance(OnboardingStage.addCard)
        coordinator.getStarted()
        assertStage(coordinator, OnboardingStage.addPrayer, "AddRequest", OnboardingStage.addPrayer)
        assertEquals(emptyList<String>(), store.writtenKeys)
    }

    @Test
    fun skipCompletes() {
        for (step in listOf("Welcome", "CreateCard", "AddRequest", "PrayerTimeHighlight")) {
            val coordinator = make(step = step)
            coordinator.skip()
            assertStage(coordinator, OnboardingStage.complete, "Complete", activeTip = null)
            assertEquals(true, store.values["OnboardingComplete"])
        }
    }

    @Test
    fun replayRestarts() {
        for (step in listOf("Welcome", "CreateCard", "AddRequest", "PrayerTimeHighlight", "Complete")) {
            val coordinator = make(step = step, complete = step == "Complete")
            store.writtenKeys.clear()
            coordinator.replay()
            assertStage(coordinator, OnboardingStage.welcome, "Welcome", activeTip = null)
            assertTrue(coordinator.showsWelcome)
            assertEquals(false, store.values["OnboardingComplete"])
            assertEquals(listOf("OnboardingComplete", "OnboardingStep"), store.writtenKeys)
        }
    }

    @Test
    fun deepLinkSessionWritesNothing() {
        val coordinator = make()
        store.writtenKeys.clear()
        coordinator.markDeepLinkSession()
        assertEquals(OnboardingState(OnboardingStage.welcome, isDeepLinkSession = true), coordinator.state.value)
        assertTrue(coordinator.isDeepLinkSession)
        assertFalse(coordinator.showsWelcome)
        assertEquals(emptyList<String>(), store.writtenKeys)
    }

    @Test
    fun deepLinkSessionDeactivatesTips() {
        for (step in listOf("CreateCard", "AddRequest", "PrayerTimeHighlight")) {
            val coordinator = make(step = step)
            val stage = coordinator.stage
            assertEquals(stage, coordinator.state.value.activeTip)
            coordinator.markDeepLinkSession()
            assertNull(coordinator.state.value.activeTip)
            assertEquals(stage, coordinator.stage)
        }
    }

    @Test
    fun aMarkedSessionStillStoresEachStageAndKeepsTheMark() {
        val coordinator = make()
        coordinator.markDeepLinkSession()
        coordinator.getStarted()
        assertStage(coordinator, OnboardingStage.addCard, "CreateCard", activeTip = null)
        coordinator.advance(OnboardingStage.addCard)
        assertStage(coordinator, OnboardingStage.addPrayer, "AddRequest", activeTip = null)
        coordinator.skip()
        assertStage(coordinator, OnboardingStage.complete, "Complete", activeTip = null)
        coordinator.replay()
        assertStage(coordinator, OnboardingStage.welcome, "Welcome", activeTip = null)
        assertTrue(coordinator.isDeepLinkSession)
        assertFalse(coordinator.showsWelcome)
        assertFalse(OnboardingCoordinator(AppPreferences(store)).isDeepLinkSession)
    }
}
