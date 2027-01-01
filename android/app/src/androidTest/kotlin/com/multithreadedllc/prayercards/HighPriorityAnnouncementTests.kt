package com.multithreadedllc.prayercards

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.ceil
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val OLDER = "older-host"
private const val NEWER = "newer-host"

/** What [HighPriorityAnnouncement.post] puts in the hosts that are composed. */
@RunWith(AndroidJUnit4::class)
class HighPriorityAnnouncementTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var showsOlder by mutableStateOf(true)
    private var showsNewer by mutableStateOf(false)

    private fun start() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            if (showsOlder) HighPriorityAnnouncementHost(Modifier.testTag(OLDER))
            if (showsNewer) HighPriorityAnnouncementHost(Modifier.testTag(NEWER))
        }
        pass(50)
    }

    private fun pass(millis: Long) = compose.mainClock.advanceTimeBy(millis)

    private fun change(write: () -> Unit) {
        compose.runOnUiThread(write)
        pass(50)
    }

    private fun post(message: String) = change { HighPriorityAnnouncement.post(message) }

    private fun holding(message: String) = compose.onAllNodes(hasContentDescription(message))

    private fun assertOnlyIn(host: String, message: String) {
        holding(message).assertCountEquals(1)
        compose.onAllNodes(hasContentDescription(message) and hasAnyAncestor(hasTestTag(host))).assertCountEquals(1)
    }

    @Test
    fun aMessageIsHeldByOnePoliteRegionThatDrawsNothing() {
        start()

        post("5 cards")

        holding("5 cards").assertCountEquals(1)
        val region = compose.onNode(hasContentDescription("5 cards"))
        region.assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
        val node = region.fetchSemanticsNode()
        assertFalse(SemanticsProperties.Text in node.config)
        val side = ceil(compose.activity.resources.displayMetrics.density).toInt()
        assertTrue(node.size.width in 1..side)
        assertTrue(node.size.height in 1..side)
    }

    @Test
    fun aRepeatedMessageIsAChangeAgain() {
        start()

        post("5 cards")
        val first = compose.onNode(hasContentDescription("5 cards")).fetchSemanticsNode().id
        post("5 cards")

        holding("5 cards").assertCountEquals(1)
        assertNotEquals(first, compose.onNode(hasContentDescription("5 cards")).fetchSemanticsNode().id)
    }

    @Test
    fun aMessageIsGoneThreeSecondsAfterItWasPosted() {
        start()
        post("1 card")
        pass(2_000)
        post("2 cards")

        pass(2_800)
        holding("1 card").assertCountEquals(0)
        holding("2 cards").assertCountEquals(1)

        pass(300)
        holding("2 cards").assertCountEquals(0)
    }

    @Test
    fun theHostComposedLastSpeaksAndStartsEmpty() {
        start()
        post("1 card")

        change { showsNewer = true }
        assertOnlyIn(OLDER, "1 card")

        post("2 cards")
        assertOnlyIn(NEWER, "2 cards")

        change { showsNewer = false }
        holding("2 cards").assertCountEquals(0)
        post("3 cards")
        assertOnlyIn(OLDER, "3 cards")
    }

    @Test
    fun aPostWithNoHostIsDropped() {
        showsOlder = false
        start()

        post("1 card")
        change { showsOlder = true }

        holding("1 card").assertCountEquals(0)
    }
}
