package com.multithreadedllc.prayercards.sharing

import android.content.Intent
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.Stage
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayloadClassifier
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val PLAIN_TEXT = "text/plain"
private const val CARD_TITLE = "Prayer List"

/**
 * Text that reaches the app's own activity as the text selection menu's `PROCESS_TEXT` intent or the share
 * sheet's `SEND` intent.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SharedTextImportFlowTests : InboundIntentTest() {
    /** A header and two prayers, both named for the test. */
    private fun text(name: String = "Heal") =
        "${CARD_TITLE.uppercase()}\n- ${named(name)}\n- ${named("Guide")}"

    private fun expected(name: String = "Heal") = SharePayload.Card(
        CARD_TITLE,
        listOf(SharedPrayer(named(name), null), SharedPrayer(named("Guide"), null)),
    )

    private fun intent(action: String) = Intent(action).setType(PLAIN_TEXT).setPackage(context.packageName)

    private fun selection(text: CharSequence?) = intent(Intent.ACTION_PROCESS_TEXT)
        .apply { if (text != null) putExtra(Intent.EXTRA_PROCESS_TEXT, text) }

    private fun share(text: CharSequence?) = intent(Intent.ACTION_SEND)
        .apply { if (text != null) putExtra(Intent.EXTRA_TEXT, text) }

    // As Chrome and Gmail send it.
    private fun styled(text: String) = SpannableString(text).apply {
        setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Confirm Import shows the prayers of [text] under its Card Title. */
    private fun awaitImport(name: String = "Heal") {
        awaitImportWith(CARD_TITLE)
        val head = services.inboundShare.queue.value.first()
        assertEquals(InboundShareHandler.Content.Payload(expected(name)), head.content)
        assertEquals(CARD_TITLE, head.cardTitle)
    }

    private fun cardCount() = checkNotNull(services.database).read { PrayerCardRecord.fetchAll(it) }.size

    private fun moveToTheBackground(app: MainActivity) {
        instrumentation.runOnMainSync { app.moveTaskToBack(true) }
        await("the app in the background") { activities(Stage.STOPPED).firstOrNull { it === app } }
    }

    @Test
    fun selectedTextWithTheAppClosedOpensConfirmImport() {
        assertEquals(emptyList<MainActivity>(), alive())

        send(selection(text()))

        awaitImport()
        assertFalse(services.inboundShare.isDeepLinkSession.value)
    }

    @Test
    fun sharedTextWithTheAppClosedOpensConfirmImport() {
        assertEquals(emptyList<MainActivity>(), alive())

        send(share(text()))

        awaitImport()
    }

    @Test
    fun styledSelectionWithTheAppOpenImportsAsThePlainText() {
        val app = launch()

        send(selection(styled(text())))

        awaitImport()
        assertEquals(listOf(app), alive())
    }

    @Test
    fun styledShareWithTheAppOpenImportsAsThePlainText() {
        val app = launch()

        send(share(styled(text())))

        awaitImport()
        assertEquals(listOf(app), alive())
    }

    @Test
    fun selectionAndShareReachTheAppInTheBackground() {
        val app = launch()
        moveToTheBackground(app)

        send(selection(text()))

        awaitImport()
        closeImport()
        awaitEmptyQueue()
        moveToTheBackground(app)

        send(share(text("Comfort")))

        awaitImport("Comfort")
        assertEquals(listOf(app), alive())
    }

    @Test
    fun aShareWithOnlyAFileShowsNoTextAndOkShowsTheNextAndSavesNothing() {
        launch()
        val cards = cardCount()
        send(share(null).putExtra(Intent.EXTRA_STREAM, fileUri("only-a-file", "a".encodeToByteArray())))
        awaitError(R.string.no_text_to_save)
        send(selection(text()))
        await("both items") { (services.inboundShare.queue.value.size == 2).takeIf { it } }
        compose.onNode(confirmImport).assertDoesNotExist()

        closeError()

        awaitImport()
        closeImport()
        awaitEmptyQueue()
        assertEquals(cards, cardCount())
    }

    @Test
    fun blankTextAndASelectionWithNoTextShowNoText() {
        launch()

        for (intent in listOf(selection(" \n "), share("   "), selection(null))) {
            send(intent)

            awaitError(R.string.no_text_to_save)
            closeError()
            awaitEmptyQueue()
        }
        compose.onNode(confirmImport).assertDoesNotExist()
    }

    @Test
    fun textOverTheLimitShowsThatItIsTooLong() {
        // Three bytes each in UTF-8 and two in the parcel, so the intent stays under the system's limit.
        val tooLong = "\u20AC".repeat(SharePayloadClassifier.maxPayloadBytes / 3 + 1)

        send(share(tooLong))

        awaitError(R.string.text_too_long_to_save)
        closeError()
        awaitEmptyQueue()
    }

    @Test
    fun rotationAndRecreationImportATextOnce() {
        send(selection(text()))
        awaitImport()

        recreate()

        awaitImport()
        assertEquals(1, services.inboundShare.queue.value.size)
        closeImport()
        awaitEmptyQueue()

        recreate()

        awaitHome()
        compose.onNode(confirmImport).assertDoesNotExist()
        assertTrue(services.inboundShare.isIdle)
    }

    @Test
    fun anIntentThatRecentsBringsAgainImportsNothing() {
        send(share(text()).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))

        awaitHome()
        compose.waitForIdle()

        assertTrue(services.inboundShare.isIdle)
        compose.onNode(confirmImport).assertDoesNotExist()
    }

    @Test
    fun theSameTextTwiceWhileTheFirstWaitsShowsOnce() {
        val app = launch()
        send(selection(text()))
        awaitImport()
        val delivered = CountDownLatch(1)
        instrumentation.runOnMainSync { app.addOnNewIntentListener { delivered.countDown() } }

        send(selection(text()))

        assertTrue(delivered.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
        // The activity takes the intent in the same main thread message, so this runs after it has.
        instrumentation.runOnMainSync {}
        await("the second read") { (services.inboundShare.pendingReads.value == 0).takeIf { it } }
        compose.waitForIdle()
        assertEquals(1, services.inboundShare.queue.value.size)
        closeImport()
        awaitEmptyQueue()
        compose.onNode(confirmImport).assertDoesNotExist()
    }

    @Test
    fun textSentForAResultFromAnotherTaskImportsOnce() {
        val app = launch()
        // Stands in for the sending app, which starts a text selection action for a result.
        val caller = instrumentation.startActivitySync(
            Intent(context, ComponentActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
        )
        try {
            instrumentation.runOnMainSync { caller.startActivityForResult(selection(text()), 0) }

            awaitImport()
            assertEquals(1, services.inboundShare.queue.value.size)
            // Android starts a second one in the sending app's task, which reads the same queue.
            assertEquals(2, alive().size)
            assertTrue(app in alive())
            closeImport()
            awaitEmptyQueue()
            compose.onNode(confirmImport).assertDoesNotExist()
        } finally {
            instrumentation.runOnMainSync { caller.finishAndRemoveTask() }
        }
    }

    @Test
    fun aTextWaitsBehindWelcomeWhichItDoesNotHoldBack() {
        useServices(suppressesOnboarding = false)

        send(share(text()))

        compose.waitUntilAtLeastOneExists(welcome, TIMEOUT_MILLIS)
        awaitWaitingItem()
        compose.onNode(welcome).assertIsDisplayed()
        compose.onNode(confirmImport).assertDoesNotExist()

        compose.onNode(hasText(string(R.string.skip_tour))).performClick()

        awaitImport()
    }

    @Test
    fun aTextWaitsForAnEditorAndKeepsTheTypedText() {
        launch()
        val field = typeInANewTag(named("Typed"))

        send(selection(text()))

        awaitWaitingItem()
        compose.onNode(field).assert(hasText(named("Typed")))
        compose.onNode(confirmImport).assertDoesNotExist()
        discardTheTag()

        awaitImport()
    }
}
