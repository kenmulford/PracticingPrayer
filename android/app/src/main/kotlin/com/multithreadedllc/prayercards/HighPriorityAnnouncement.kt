package com.multithreadedllc.prayercards

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** How long a message stays where TalkBack can find it. */
private const val MESSAGE_MILLIS = 3_000L

/** The two live regions of one [HighPriorityAnnouncementHost], which take turns. */
internal class AnnouncementRegions {
    var first by mutableStateOf("")
        private set
    var second by mutableStateOf("")
        private set
    var posts by mutableIntStateOf(0)
        private set

    // Only a change is spoken, so a message goes to the region that the one before did not use.
    fun post(message: String) {
        posts++
        val takesFirst = posts % 2 == 1
        first = if (takesFirst) message else ""
        second = if (takesFirst) "" else message
    }

    fun clear() {
        first = ""
        second = ""
    }
}

/**
 * Speaks a message that has no text on screen, through the live regions of the
 * [HighPriorityAnnouncementHost] composed last. Every window that can be on top when a message is posted needs
 * one of its own. The regions are polite, so that a message does not cut off the words of a snackbar.
 */
object HighPriorityAnnouncement {
    /** The regions of the composed hosts, in the order that they were composed. */
    internal val hosts = mutableListOf<AnnouncementRegions>()

    /** Speaks [message] once. It is dropped while no host is composed. Called on the main thread. */
    fun post(message: String) {
        hosts.lastOrNull()?.post(message)
    }

    /** Empties every host, because a posted message may say what is about to be withheld. */
    fun clear() {
        hosts.forEach { it.clear() }
    }
}

/**
 * Where [HighPriorityAnnouncement.post] speaks. It draws nothing, and goes after its window's content, so
 * that nothing covers it.
 */
@Composable
fun HighPriorityAnnouncementHost(modifier: Modifier = Modifier) {
    val regions = remember { AnnouncementRegions() }
    DisposableEffect(regions) {
        HighPriorityAnnouncement.hosts += regions
        onDispose { HighPriorityAnnouncement.hosts -= regions }
    }
    LaunchedEffect(regions, regions.posts) {
        delay(MESSAGE_MILLIS)
        regions.clear()
    }
    // A parent can hand its own size down, which the box keeps from the regions. The row keeps them apart,
    // because TalkBack does not get a node that another covers.
    Box(modifier) {
        Row {
            LiveRegion(regions.first)
            LiveRegion(regions.second)
        }
    }
}

@Composable
private fun LiveRegion(message: String) {
    Box(
        Modifier
            .size(1.dp)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = message
            },
    )
}
