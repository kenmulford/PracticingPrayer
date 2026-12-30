package com.multithreadedllc.prayercards.sharing

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.instrumentation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 15_000L

/** What [SystemPasteboard] reports for the device's own clipboard. */
@RunWith(AndroidJUnit4::class)
class SystemPasteboardTests {
    // An activity of the app's own, because Android gives only a focused app its clipboard.
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val context = instrumentation.targetContext.applicationContext
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private val pasteboard = SystemPasteboard(context)

    @Before
    fun awaitFocus() = compose.waitUntil(TIMEOUT_MILLIS) { compose.activity.hasWindowFocus() }

    @After
    fun clearTheClipboard() = instrumentation.runOnMainSync { clipboard.clearPrimaryClip() }

    private fun copy(clip: ClipData) = instrumentation.runOnMainSync { clipboard.setPrimaryClip(clip) }

    @Test
    fun aPlainTextClipHasPlainTextAndGivesIt() {
        copy(ClipData.newPlainText("SystemPasteboardTests", "Pray for Sam"))

        assertTrue(pasteboard.hasPlainText())
        assertEquals("Pray for Sam", pasteboard.string())
    }

    @Test
    fun anHtmlOnlyClipHasNoPlainText() {
        copy(ClipData.newHtmlText("SystemPasteboardTests", "Pray for Sam", "<b>Pray for Sam</b>"))

        assertFalse(pasteboard.hasPlainText())
    }

    @Test
    fun aUriClipHasNoPlainTextAndGivesNone() {
        val link = Uri.parse("https://practicingprayerapp.com/share/r?v=2&d=abc")
        copy(ClipData.newRawUri("SystemPasteboardTests", link))

        assertFalse(pasteboard.hasPlainText())
        assertNull(pasteboard.string())
    }

    @Test
    fun anEmptyClipboardHasNoPlainTextAndGivesNone() {
        clearTheClipboard()

        assertFalse(pasteboard.hasPlainText())
        assertNull(pasteboard.string())
    }
}
