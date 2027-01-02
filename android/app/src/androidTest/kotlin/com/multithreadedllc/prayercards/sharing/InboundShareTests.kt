package com.multithreadedllc.prayercards.sharing

import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.Stage
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.openNotificationSettings
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareCodec
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareEncoding
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.tapOutside
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val SHARE = "https://practicingprayerapp.com/share"

/** Share links and `.prayercard` files that reach the app's own activity as `VIEW` intents. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class InboundShareTests : InboundIntentTest() {
    private fun card(name: String) =
        SharePayload.Card(named(name), listOf(SharedPrayer(named("Prayer"), null)))

    private fun link(payload: SharePayload) = (ShareCodec.encode(payload) as ShareEncoding.Link).url

    // The body of a `.prayercard` file is what a link holds after "z.".
    private fun fileBytes(payload: SharePayload): ByteArray =
        Base64.decode(link(payload).substringAfter("d=z."), Base64.URL_SAFE)

    private fun linkIntent(url: String) = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        .addCategory(Intent.CATEGORY_BROWSABLE)
        .setPackage(context.packageName)

    private fun fileIntent(name: String, bytes: ByteArray?) = Intent(Intent.ACTION_VIEW)
        .setDataAndType(fileUri(name, bytes), "application/x-prayercard")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .setPackage(context.packageName)

    /** Confirm Import with [name] as its Card Title. */
    private fun awaitImport(name: String) = awaitImportWith(named(name))

    @Test
    fun aLinkWithTheAppClosedOpensConfirmImport() {
        assertEquals(emptyList<MainActivity>(), alive())

        send(linkIntent(link(card("Linked"))))

        awaitImport("Linked")
    }

    @Test
    fun aLinkWithTheAppOpenReachesTheRunningScreen() {
        val app = launch()

        send(linkIntent(link(card("Linked"))))

        awaitImport("Linked")
        assertEquals(listOf(app), alive())
    }

    @Test
    fun aFileWithTheAppClosedOpensConfirmImport() {
        assertEquals(emptyList<MainActivity>(), alive())

        send(fileIntent("closed", fileBytes(card("Filed"))))

        awaitImport("Filed")
    }

    @Test
    fun aFileWithTheAppOpenReachesTheRunningScreen() {
        val app = launch()

        send(fileIntent("open", fileBytes(card("Filed"))))

        awaitImport("Filed")
        assertEquals(listOf(app), alive())
    }

    @Test
    fun aLinkClosesASystemPageOpenedOverTheApp() {
        val app = launch()
        instrumentation.runOnMainSync { openNotificationSettings(app) }
        await("Settings over the app") { activities(Stage.STOPPED).firstOrNull { it === app } }

        send(linkIntent(link(card("Linked"))))

        awaitImport("Linked")
        assertEquals(app, resumed())
        assertEquals(listOf(app), alive())
    }

    @Test
    fun rotationAndRecreationImportALinkOnce() {
        send(linkIntent(link(card("Once"))))
        awaitImport("Once")

        recreate()

        awaitImport("Once")
        assertEquals(1, services.inboundShare.queue.value.size)
        closeImport()
        awaitEmptyQueue()

        recreate()

        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        compose.onNode(confirmImport).assertDoesNotExist()
        assertTrue(services.inboundShare.isIdle)
    }

    @Test
    fun theErrorDialogSurvivesRecreationAndOkClosesIt() {
        send(linkIntent("$SHARE/r?v=2&d=z.AAAA"))
        awaitError(R.string.invalid_shared_prayer_link)
        compose.onNode(hasText(string(R.string.ok)))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))

        recreate()

        awaitError(R.string.invalid_shared_prayer_link)
        compose.onNode(hasText(string(R.string.ok))).performClick()
        compose.waitUntilDoesNotExist(errorTitle, TIMEOUT_MILLIS)
        awaitEmptyQueue()

        recreate()

        compose.onNode(errorTitle).assertDoesNotExist()
    }

    @Test
    fun errorsShowOneAtATimeAndBackOrATapOutsideLetsTheNextShow() {
        launch()
        send(linkIntent("$SHARE/c?v=2&d=z.AAAA"))
        awaitError(R.string.invalid_shared_card_link)
        send(linkIntent("$SHARE/r?v=3&d=x"))
        send(fileIntent("unopenable", bytes = null))
        await("all three") { (services.inboundShare.queue.value.size == 3).takeIf { it } }
        compose.onNode(hasText(string(R.string.shared_from_newer_version))).assertDoesNotExist()

        compose.tapOutside()

        awaitError(R.string.shared_from_newer_version)
        compose.pressSystemBack()

        awaitError(R.string.invalid_shared_card_file)
        compose.onNode(hasText(string(R.string.ok))).performClick()
        compose.waitUntilDoesNotExist(errorTitle, TIMEOUT_MILLIS)
        awaitEmptyQueue()
        compose.onNode(destination(R.string.home)).assertIsDisplayed()
    }

    @Test
    fun aFileWhoseProviderDoesNotAnswerIsAnErrorAndTheLinkBehindItOpens() {
        launch()
        val file = fileIntent("hung", fileBytes(card("Hung")))
        val held = checkNotNull(file.data).buildUpon().appendQueryParameter("hold", "true").build()

        try {
            send(file.setDataAndType(held, file.type))
            send(linkIntent(link(card("Behind"))))

            awaitError(R.string.invalid_shared_card_file)
            closeError()
            awaitImport("Behind")
        } finally {
            context.contentResolver.call(held, "release", null, null)
        }
    }

    @Test
    @LargestSizes
    fun theErrorFitsAtTheLargestTextAndDisplaySize() {
        send(linkIntent("$SHARE/r?v=3&d=x"))
        awaitError(R.string.shared_from_newer_version)

        compose.onNode(hasText(string(R.string.shared_from_newer_version))).assertIsDisplayed()
        compose.assertOnScreen(compose.onNode(hasText(string(R.string.ok))))
    }

    @Test
    fun aShareLinkHoldsWelcomeBackAlsoInANewProcessAndKeepsTheStage() {
        useServices(suppressesOnboarding = false)

        send(linkIntent(link(card("First"))))

        awaitImport("First")
        compose.onNode(welcome).assertDoesNotExist()
        closeImport()
        awaitEmptyQueue()
        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        compose.onNode(welcome).assertDoesNotExist()
        assertEquals("Welcome", store.values["OnboardingStep"])
        assertNull(store.values["OnboardingComplete"])

        // What a process that the system ended comes back to: new services, and the saved instance state.
        val before = services
        useServices(suppressesOnboarding = false)
        assertNotEquals(before, services)
        recreate()

        compose.waitUntilAtLeastOneExists(destination(R.string.home), TIMEOUT_MILLIS)
        compose.onNode(welcome).assertDoesNotExist()
        assertTrue(services.onboarding.isDeepLinkSession)
        assertEquals("Welcome", store.values["OnboardingStep"])
    }

    @Test
    fun theTourAgainAfterAShareLinkStaysThroughARecreationAndALaterFileAndLink() {
        useServices(suppressesOnboarding = false)
        send(linkIntent(link(card("First"))))
        awaitImport("First")
        closeImport()
        awaitEmptyQueue()
        awaitHome()
        compose.onNode(welcome).assertDoesNotExist()

        // What "Take the Tour Again" on Help calls.
        instrumentation.runOnMainSync { services.onboarding.replay() }

        compose.waitUntilAtLeastOneExists(welcome, TIMEOUT_MILLIS)
        recreate()
        compose.waitUntilAtLeastOneExists(welcome, TIMEOUT_MILLIS)
        assertFalse(services.onboarding.isDeepLinkSession)

        send(fileIntent("later", fileBytes(card("Filed"))))

        awaitWaitingItem()
        compose.onNode(welcome).assertIsDisplayed()
        assertFalse(services.onboarding.isDeepLinkSession)
        compose.onNode(hasText(string(R.string.get_started))).performClick()
        awaitImport("Filed")
        closeImport()
        awaitEmptyQueue()

        send(linkIntent(link(card("Linked"))))

        awaitImport("Linked")
        closeImport()
        awaitEmptyQueue()
        assertFalse(services.onboarding.isDeepLinkSession)
        compose.onNode(destination(R.string.cards)).performClick()
        compose.waitUntilAtLeastOneExists(hasText(string(R.string.give_it_a_name)), TIMEOUT_MILLIS)
    }

    @Test
    fun aFileWaitsBehindWelcome() {
        useServices(suppressesOnboarding = false)

        send(fileIntent("first", fileBytes(card("Waiting"))))

        compose.waitUntilAtLeastOneExists(welcome, TIMEOUT_MILLIS)
        awaitWaitingItem()
        compose.onNode(confirmImport).assertDoesNotExist()

        compose.onNode(hasText(string(R.string.skip_tour))).performClick()

        awaitImport("Waiting")
    }

    @Test
    fun anItemWaitsForAnEditorAndKeepsTheTypedText() {
        launch()
        val field = typeInANewTag(named("Typed"))

        send(linkIntent(link(card("Later"))))

        awaitWaitingItem()
        compose.onNode(field).assert(hasText(named("Typed")))
        compose.onNode(confirmImport).assertDoesNotExist()
        discardTheTag()

        awaitImport("Later")
    }

    @Test
    fun aWaitingReminderTapIsTakenAfterTheQueueIsEmpty() {
        launch()
        send(linkIntent("$SHARE/r?v=3&d=x"))
        awaitError(R.string.shared_from_newer_version)

        instrumentation.runOnMainSync { services.tapHandler.receiveTap() }
        compose.waitForIdle()

        assertNotNull(services.tapHandler.state.value.takeIf { it.hasPendingTap })
        compose.onNode(hasText(string(R.string.ok))).performClick()
        // Not `await`, whose sleep draws no frame, so the closed dialog would never be composed.
        compose.waitUntil(TIMEOUT_MILLIS) { !services.tapHandler.state.value.hasPendingTap }
    }
}
