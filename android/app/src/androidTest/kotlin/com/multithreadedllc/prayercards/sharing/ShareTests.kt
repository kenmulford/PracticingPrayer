package com.multithreadedllc.prayercards.sharing

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.content.IntentCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthenticating
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareCodec
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareDecodeResult
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val PRAYERCARD_TYPE = "application/x-prayercard"

/**
 * Share from Home over a database of the test's own, whose cards and prayers carry the test's name. The
 * system's sheet is caught as it is asked for, so that it never opens.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ShareTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private var services: AppServices? = null

    @Volatile
    private var chooser: Intent? = null

    private val sheet = object : Instrumentation.ActivityMonitor() {
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            if (intent.action != Intent.ACTION_CHOOSER) return null
            chooser = intent
            return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
        }
    }

    private val name: String
        get() = testName.methodName

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("ShareTests-$name")

    @Before
    fun catchTheSheet() = instrumentation.addMonitor(sheet)

    @After
    fun closeDatabase() {
        instrumentation.removeMonitor(sheet)
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    // A queue of its own, so that no message of an earlier test is shown first.
    @Composable
    private fun Themed(content: @Composable () -> Unit) {
        val snackbar = remember { AppSnackbar() }
        PracticingPrayerTheme { CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content) }
    }

    private fun openServices(): AppServices {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        val opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
            authenticator = DeviceOwnerAuthenticating { DeviceOwnerAuthOutcome.Success },
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        services = opened
        return opened
    }

    private fun AppServices.addCard(
        title: String,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
    ): Long = CardMutations(checkNotNull(database), preferences)
        .create(CardDraft(title, protectionMode = protection), LocalDateTime.now())
        .id

    private fun AppServices.addPrayer(cardId: Long, title: String, details: String? = null): Long =
        PrayerStore(checkNotNull(database))
            .create(PrayerDraft(cardId, title, details), LocalDateTime.now())

    private fun startOnHome(services: AppServices) {
        compose.setContent { Themed { AppShell(services) } }
        compose.onNode(destination(R.string.home)).assertIsSelected()
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun row(text: String) = hasText(text) and hasClickAction()

    // A collection's page draws a card as one item that has a description and no text.
    private fun card(title: String) = hasContentDescription("$title, ", substring = true) and hasClickAction()

    private fun button(description: Int) = hasContentDescription(string(description))

    private fun await(matcher: SemanticsMatcher) =
        compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun open(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
    }

    /** Opens the page of the card [title], which is in no collection. */
    private fun openFromCardsTab(title: String) {
        compose.onNode(destination(R.string.cards)).performClick()
        open(row(string(R.string.loose_cards)))
        open(card(title))
    }

    private fun longPress(title: String) {
        await(row(title))
        compose.onNode(row(title)).performTouchInput { longClick() }
    }

    private fun menuLabels(): List<String> {
        val items = hasClickAction() and hasAnyAncestor(isPopup())
        await(items)
        return compose.onAllNodes(items).fetchSemanticsNodes().map { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }
        }
    }

    private fun actionLabels(title: String) =
        compose.onNode(row(title)).fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label }

    /** The intent the sheet was asked to send. */
    private fun sent(): Intent {
        compose.waitUntil(TIMEOUT_MILLIS) { chooser != null }
        return checkNotNull(
            IntentCompat.getParcelableExtra(checkNotNull(chooser), Intent.EXTRA_INTENT, Intent::class.java),
        )
    }

    @Test
    fun aPrayerPageSharesItsPrayerAsText() {
        val services = openServices()
        val card = "Card $name"
        val prayer = "Prayer $name"
        services.addPrayer(services.addCard(card), prayer, "Details $name")
        startOnHome(services)
        openFromCardsTab(card)
        open(row(prayer))

        await(button(R.string.share) and isEnabled())
        compose.onNode(button(R.string.share)).performClick()

        val send = sent()
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals(prayer, send.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals(prayer, send.getStringExtra(Intent.EXTRA_TITLE))
        val body = send.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        assertTrue(body, body.startsWith("https://practicingprayerapp.com/share/r?v=2&d=z."))
        assertTrue(body, body.endsWith("\n\n$prayer\nDetails $name\n\n(Shared via Practicing Prayer)"))
    }

    @Test
    fun aCardTooLongForALinkIsSharedAsAFile() {
        val services = openServices()
        val card = "Card $name"
        val details = Random(42).let { random -> String(CharArray(4000) { ('a' + random.nextInt(26)) }) }
        services.addPrayer(services.addCard(card), "Prayer $name", details)
        startOnHome(services)
        openFromCardsTab(card)

        await(button(R.string.share) and isEnabled())
        compose.onNode(button(R.string.share)).performClick()

        val send = sent()
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals(PRAYERCARD_TYPE, send.type)
        assertEquals(card, send.getStringExtra(Intent.EXTRA_TITLE))
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val address = checkNotNull(IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals("content", address.scheme)
        assertEquals("${instrumentation.targetContext.packageName}.prayercards", address.authority)
        assertEquals(address, send.clipData?.getItemAt(0)?.uri)
        assertEquals(PRAYERCARD_TYPE, compose.activity.contentResolver.getType(address))
        val data = checkNotNull(compose.activity.contentResolver.openInputStream(address)).use { it.readBytes() }
        val payload = (ShareCodec.decode(data) as ShareDecodeResult.Payload).payload as SharePayload.Card
        assertEquals(card, payload.title)
    }

    @Test
    fun aPrayerRowOffersShareInItsMenuAndToAScreenReader() {
        val services = openServices()
        val prayer = "Prayer $name"
        services.addPrayer(services.addCard("Card $name"), prayer)
        startOnHome(services)
        compose.onNode(destination(R.string.prayers)).performClick()
        await(row(prayer))
        val expected = listOf(R.string.pray, R.string.share, R.string.mark_answered, R.string.edit, R.string.delete)
            .map(::string)
        assertEquals(expected, actionLabels(prayer))

        longPress(prayer)
        assertEquals(expected, menuLabels())
        compose.onNode(row(string(R.string.share)) and hasAnyAncestor(isPopup())).performClick()

        assertEquals(prayer, sent().getStringExtra(Intent.EXTRA_SUBJECT))
    }

    @Test
    fun aProtectedCardOffersNoShare() {
        val services = openServices()
        val card = "Card $name"
        val prayer = "Prayer $name"
        services.addPrayer(services.addCard(card, CardProtectionMode.LockedVisible), prayer)
        compose.runOnUiThread { services.confidential.toggle() }
        startOnHome(services)
        compose.waitUntil(TIMEOUT_MILLIS) { services.confidential.isUnlocked.value }
        openFromCardsTab(card)
        await(row(prayer))

        compose.onNode(button(R.string.share)).assertDoesNotExist()
        assertTrue(string(R.string.share) !in actionLabels(prayer))
        longPress(prayer)
        assertTrue(string(R.string.share) !in menuLabels())
        compose.pressSystemBack()
        compose.waitUntilDoesNotExist(isPopup(), TIMEOUT_MILLIS)
        compose.onNode(row(prayer)).performClick()
        await(button(R.string.edit_prayer))

        compose.onNode(button(R.string.share)).assertDoesNotExist()
    }

    @Test
    fun aCardWithNoPrayerShowsShareDisabled() {
        val services = openServices()
        val card = "Card $name"
        services.addCard(card)
        startOnHome(services)
        openFromCardsTab(card)
        await(button(R.string.edit_card))

        compose.onNode(button(R.string.share)).assertIsNotEnabled()

        // The bar's button stays off and the others stay on.
        compose.onNode(button(R.string.edit_card)).assertIsEnabled()
    }
}
