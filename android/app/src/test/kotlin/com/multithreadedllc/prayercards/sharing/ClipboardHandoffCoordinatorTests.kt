package com.multithreadedllc.prayercards.sharing

import com.multithreadedllc.prayercards.cards.MemoryKeyValueStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.sharing.ClipboardHandoffCoordinator.Prompt
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val LINK = "https://practicingprayerapp.com/share/r?v=2&d=abc"

/** The cases of the iOS ClipboardHandoffCoordinatorTests, then the single run and a clip with no link. */
class ClipboardHandoffCoordinatorTests {
    private class FakePasteboard(private val text: String?, private val hasText: Boolean) : PasteboardReading {
        var throwsOnDetect = false
        var detectCalls = 0
            private set
        var stringCalls = 0
            private set

        override fun hasPlainText(): Boolean {
            detectCalls++
            if (throwsOnDetect) throw SecurityException()
            return hasText
        }

        override fun string(): String? {
            stringCalls++
            return text
        }
    }

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryKeyValueStore())

    @After
    fun cancelReads() = scope.cancel()

    private fun make(pasteboard: FakePasteboard): Pair<ClipboardHandoffCoordinator, InboundShareHandler> {
        val inbound = InboundShareHandler(scope) { throw IOException() }
        return ClipboardHandoffCoordinator(preferences, pasteboard, inbound) to inbound
    }

    @Test
    fun matchPromptsWithoutReadingString() {
        val pasteboard = FakePasteboard(LINK, hasText = true)
        val (coordinator, _) = make(pasteboard)
        coordinator.run(isEligible = true)

        assertTrue(preferences.shareHandoffPrompted)
        assertEquals(Prompt.Import, coordinator.prompt.value)
        assertFalse(coordinator.isFinished.value)
        assertEquals(0, pasteboard.stringCalls)
    }

    @Test
    fun noMatchFinishesQuietly() {
        val (coordinator, _) = make(FakePasteboard(text = null, hasText = false))
        coordinator.run(isEligible = true)

        assertFalse(preferences.shareHandoffPrompted)
        assertNull(coordinator.prompt.value)
        assertTrue(coordinator.isFinished.value)
    }

    @Test
    fun throwingDetectionFinishesQuietly() {
        val pasteboard = FakePasteboard(LINK, hasText = true)
        pasteboard.throwsOnDetect = true
        val (coordinator, _) = make(pasteboard)
        coordinator.run(isEligible = true)

        assertFalse(preferences.shareHandoffPrompted)
        assertNull(coordinator.prompt.value)
        assertTrue(coordinator.isFinished.value)
    }

    @Test
    fun alreadyPromptedSkipsDetection() {
        preferences.shareHandoffPrompted = true
        val pasteboard = FakePasteboard(LINK, hasText = true)
        val (coordinator, _) = make(pasteboard)
        coordinator.run(isEligible = true)

        assertEquals(0, pasteboard.detectCalls)
        assertNull(coordinator.prompt.value)
        assertTrue(coordinator.isFinished.value)
    }

    @Test
    fun ineligibleSkipsDetection() {
        val pasteboard = FakePasteboard(LINK, hasText = true)
        val (coordinator, _) = make(pasteboard)
        coordinator.run(isEligible = false)

        assertEquals(0, pasteboard.detectCalls)
        assertFalse(preferences.shareHandoffPrompted)
        assertTrue(coordinator.isFinished.value)
    }

    @Test
    fun importHandsShareLinkToHandler() {
        val (coordinator, inbound) = make(FakePasteboard("$LINK\nPray for me", hasText = true))
        coordinator.run(isEligible = true)
        coordinator.importClipboard()

        assertTrue(inbound.isDeepLinkSession.value)
        assertNull(coordinator.prompt.value)
        assertTrue(coordinator.isFinished.value)
    }

    @Test
    fun foreignURLShowsNothingFound() {
        val (coordinator, inbound) = make(FakePasteboard("https://example.com", hasText = true))
        coordinator.run(isEligible = true)
        coordinator.importClipboard()

        assertEquals(Prompt.NothingFound, coordinator.prompt.value)
        assertFalse(coordinator.isFinished.value)
        assertFalse(inbound.isDeepLinkSession.value)

        coordinator.acknowledgeNothingFound()

        assertNull(coordinator.prompt.value)
        assertTrue(coordinator.isFinished.value)
    }

    @Test
    fun cancelFinishes() {
        val pasteboard = FakePasteboard(LINK, hasText = true)
        val (coordinator, _) = make(pasteboard)
        coordinator.run(isEligible = true)
        coordinator.cancel()

        assertNull(coordinator.prompt.value)
        assertTrue(coordinator.isFinished.value)
        assertEquals(0, pasteboard.stringCalls)
    }

    @Test
    fun onlyTheFirstRunActs() {
        val pasteboard = FakePasteboard(LINK, hasText = true)
        val (coordinator, _) = make(pasteboard)
        coordinator.run(isEligible = false)
        coordinator.run(isEligible = true)

        assertEquals(0, pasteboard.detectCalls)
        assertNull(coordinator.prompt.value)
    }

    @Test
    fun aClipWithNoTextOrNoLinkShowsNothingFound() {
        listOf(null, "", "  \n ", "Pray for me").forEach { text ->
            preferences.shareHandoffPrompted = false
            val (coordinator, inbound) = make(FakePasteboard(text, hasText = true))
            coordinator.run(isEligible = true)
            coordinator.importClipboard()

            assertEquals("$text", Prompt.NothingFound, coordinator.prompt.value)
            assertFalse("$text", inbound.isDeepLinkSession.value)
        }
    }
}
