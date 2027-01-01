package com.multithreadedllc.prayercards

import android.content.res.Resources
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.filters.SdkSuppress
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResult.AccessibilityCheckResultType
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityHierarchyCheck
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityViewCheckResult
import com.google.android.apps.common.testing.accessibility.framework.checks.DuplicateSpeakableTextCheck
import com.google.android.apps.common.testing.accessibility.framework.checks.SpeakableTextPresentCheck
import com.google.android.apps.common.testing.accessibility.framework.checks.TextContrastCheck
import com.google.android.apps.common.testing.accessibility.framework.checks.TouchTargetSizeCheck
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityValidator
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityViewCheckException
import com.multithreadedllc.prayercards.confidential.DeviceOwnerAuthOutcome
import com.multithreadedllc.prayercards.confidential.StubDeviceOwnerAuthenticator
import com.multithreadedllc.prayercards.`import`.confirmImportEntry
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import com.multithreadedllc.prayercards.prayers.scrollTo
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.hamcrest.BaseMatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.junit.runners.model.Statement

private const val TIMEOUT_MILLIS = 10_000L

private const val SETTLE_MILLIS = 500L
private const val COLLECTION = "Audit Collection"
private const val CARD = "Audit Card"
private const val PRAYER = "Audit Prayer"
private const val DETAILS = "Audit details"
private const val ANSWERED = "Audit Answered"
private const val TAG = "Audit Tag"
private const val SHARED_CARD = "Audit Shared Card"

private val isActionable =
    SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick) or
        SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick)

/**
 * A finding that the checks let pass: [count] reports of [check] on the element whose content description or
 * text is [element], or null for one with neither, for the [reason] that was measured.
 */
private data class LeftOut(
    val check: Class<out AccessibilityHierarchyCheck>,
    val element: String?,
    val count: Int,
    val reason: String,
)

/** Takes as many findings as the entries count and no more, so that one more still fails. */
private class Allowance(leftOut: List<LeftOut>) {
    private val left = leftOut.associateWith { it.count }.toMutableMap()

    fun takes(check: Class<*>, element: String?): Boolean {
        val entry = left.keys.firstOrNull { left.getValue(it) > 0 && it.check == check && it.element == element }
            ?: return false
        left[entry] = left.getValue(entry) - 1
        return true
    }
}

/** The words of a disabled button, whose contrast ATF still measures. */
private fun disabled(words: String) = LeftOut(
    TextContrastCheck::class.java,
    words,
    1,
    "The button is disabled, and WCAG 1.4.3 sets no contrast for a disabled control",
)

/** A filled field, where ATF takes the border for the text. */
private fun field(text: String) = LeftOut(
    TextContrastCheck::class.java,
    text,
    1,
    "Measured on the field's border at 3.19:1, over the 3:1 of WCAG 1.4.11. Its text is onSurface, over 13:1",
)

/** The device in light or in dark for one test, set before the activity starts so that it starts in it. */
private class NightModeRule(private val isNight: Boolean) : TestRule {
    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            // The command answers "Night mode: no", and takes the word after the colon.
            val found = shell("cmd uimode night").substringAfter(':').trim()
            shell("cmd uimode night ${if (isNight) "yes" else "no"}")
            try {
                // The app hears of the change after the command has ended.
                val deadline = SystemClock.uptimeMillis() + TIMEOUT_MILLIS
                while (Resources.getSystem().configuration.isNightModeActive != isNight &&
                    SystemClock.uptimeMillis() < deadline
                ) {
                    SystemClock.sleep(50)
                }
                base.evaluate()
            } finally {
                shell("cmd uimode night $found")
            }
        }
    }
}

/**
 * The accessibility checks on each main screen, in light and in dark. A screen test starts on Home over a
 * database of its own, gets to its screen by taps, and checks the window that holds it with ATF and with a
 * measure of each touch target. The last tests show that both fail on screens built to fail them.
 */
@OptIn(ExperimentalTestApi::class)
@SdkSuppress(minSdkVersion = 34)
@RunWith(Parameterized::class)
class AccessibilityAuditTests(theme: String) {
    private val isNight = theme == "dark"
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(NightModeRule(isNight)).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private var opened: AppServices? = null
    private val services: AppServices get() = checkNotNull(opened)

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("AccessibilityAuditTests-${testName.methodName}")

    @After
    fun closeDatabase() {
        scope.cancel()
        opened?.database?.close()
        directory.deleteRecursively()
    }

    @Test
    fun home() {
        startOnHome()
        checkScreen(hasContentDescription("Unanswered, 1 prayer"))
    }

    @Test
    fun collections() {
        openCollections()
        checkScreen(row(COLLECTION))
    }

    @Test
    fun aCollection() {
        openCollection()
        checkScreen(cardOnPage(CARD))
    }

    @Test
    fun aCard() {
        openCollection()
        click(cardOnPage(CARD))
        await(row(PRAYER))
        checkScreen(row(PRAYER))
    }

    @Test
    fun prayers() {
        openTab(R.string.prayers)
        await(row(PRAYER))
        checkScreen(row(PRAYER))
    }

    @Test
    fun aPrayer() {
        openTab(R.string.prayers)
        click(row(PRAYER))
        val heading = hasText(PRAYER) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        await(heading)
        await(hasText(DETAILS))
        checkScreen(
            heading,
            LeftOut(
                DuplicateSpeakableTextCheck::class.java,
                null,
                1,
                "The page's Tags heading and the Tags destination are each named for what they are",
            ),
        )
    }

    @Test
    fun tags() {
        openTab(R.string.tags)
        await(row(TAG))
        checkScreen(row(TAG))
    }

    @Test
    fun aTag() {
        openTab(R.string.tags)
        click(row(TAG))
        await(row(PRAYER))
        checkScreen(row(PRAYER))
    }

    @Test
    fun prayerTime() {
        startOnHome()
        click(row(string(R.string.prayer_time)))
        val allPrayers = row(string(R.string.all_prayers))
        await(allPrayers)
        compose.onNode(allPrayers).performScrollTo().performClick()
        await(hasText(CARD, substring = true))
        await(hasContentDescription(string(R.string.i_prayed_for, PRAYER)))
        checkScreen(hasContentDescription(string(R.string.close_prayer_time)), disabled(string(R.string.previous)))
    }

    @Test
    fun quickAdd() {
        startOnHome()
        click(hasContentDescription(string(R.string.quick_add)) and hasClickAction())
        val save = hasText(string(R.string.save)) and isNotEnabled()
        await(save)
        await(hasText(string(R.string.quick_add)))
        checkScreen(save, disabled(string(R.string.save)))
    }

    @Test
    fun settings() {
        openTab(R.string.settings)
        await(row(string(R.string.app_settings)))
        checkScreen(row(string(R.string.app_settings)))
    }

    @Test
    fun appSettings() {
        openSettingsPage(R.string.app_settings)
        val allow = row(string(R.string.allow_notifications))
        await(allow)
        checkScreen(allow)
    }

    @Test
    fun settingsCollections() {
        openSettingsPage(R.string.collections)
        await(row(COLLECTION))
        checkScreen(row(COLLECTION))
    }

    @Test
    fun backupAndRestore() {
        openSettingsPage(R.string.backup_and_restore)
        await(row(string(R.string.back_up_now)))
        await(row(string(R.string.restore_from_backup_ellipsis)))
        checkScreen(row(string(R.string.back_up_now)))
    }

    @Test
    fun help() {
        openSettingsPage(R.string.help)
        await(row(string(R.string.take_the_tour_again)))
        checkScreen(row(string(R.string.take_the_tour_again)))
    }

    @Test
    fun about() {
        openSettingsPage(R.string.about)
        await(row(string(R.string.privacy_policy)))
        checkScreen(row(string(R.string.privacy_policy)))
    }

    @Test
    fun welcome() {
        openSettingsPage(R.string.help)
        click(row(string(R.string.take_the_tour_again)))
        await(row(string(R.string.get_started)))
        checkScreen(row(string(R.string.get_started)))
    }

    @Test
    fun confirmImport() {
        openSeeded()
        lateinit var navigator: Navigator
        // Over a stand-in Home, because the app's own shell keeps its navigator to itself.
        show {
            AppShell(
                phase = AppServices.Phase.Open,
                databaseGeneration = 0,
                onTryAgain = {},
                entries = { current ->
                    navigator = current
                    entry(AppTab.Home) {
                        ListScaffold(state = ListContentState.Empty(title = "Audit Home")) {}
                    }
                    confirmImportEntry(services, current)
                },
            )
        }
        val payload = SharePayload.Card(
            SHARED_CARD,
            listOf(SharedPrayer(PRAYER, null), SharedPrayer("Audit Shared Prayer", null)),
        )
        val draft = runBlocking { withTimeout(TIMEOUT_MILLIS) { services.importDrafts.create(payload) } }
        compose.runOnIdle { navigator.open(EditorRoute.ConfirmImport(draft)) }
        val title = hasText(string(R.string.confirm_import))
        await(hasText(SHARED_CARD))
        await(hasText(PRAYER))
        checkScreen(
            title,
            LeftOut(
                DuplicateSpeakableTextCheck::class.java,
                null,
                1,
                "Each prayer has a Details field of its own, which is read after its title",
            ),
            field(SHARED_CARD),
            field(PRAYER),
            field("Audit Shared Prayer"),
        )

        compose.scrollTo("target")
        click(row(string(R.string.existing_card)))
        click(
            hasContentDescription(
                string(R.string.label_and_value, string(R.string.card), string(R.string.none)),
            ),
        )
        click(hasText(CARD) and isSelectable())
        compose.waitUntilDoesNotExist(hasText(string(R.string.select_card)), TIMEOUT_MILLIS)
        await(hasText(string(R.string.save)) and isEnabled())
        compose.scrollTo("wont-be-added")
        await(hasText(string(R.string.already_on_this_card_count, 1)))
        checkScreen(title, field("Audit Shared Prayer"))
    }

    @Test
    fun aButtonWithNoNameFails() {
        show { Proof { UnnamedButton() } }

        assertFinds(SpeakableTextPresentCheck::class.java, windowOf(isActionable))
    }

    @Test
    fun aTouchTargetUnder48DpFails() {
        show {
            Proof {
                val found = LocalViewConfiguration.current
                // Or Compose widens the target to 48 dp by itself.
                CompositionLocalProvider(
                    LocalViewConfiguration provides object : ViewConfiguration by found {
                        override val minimumTouchTargetSize = DpSize.Zero
                    },
                ) {
                    Box(Modifier.size(24.dp).clickable {}.semantics { contentDescription = "Small" })
                }
            }
        }
        val window = windowOf(isActionable)

        assertFinds(TouchTargetSizeCheck::class.java, window)
        assertThrows(AssertionError::class.java) { assertTargets(window, emptyList()) }
    }

    @Test
    fun textWithTooLittleContrastFails() {
        show {
            Proof {
                Text("Faint words", Modifier.background(Color.White).padding(16.dp), color = Color(0xFFBBBBBB))
            }
        }

        assertFinds(TextContrastCheck::class.java, windowOf(hasText("Faint words")))
    }

    @Test
    fun aSecondButtonWithNoNameStillFailsWhenOneIsLeftOut() {
        show {
            Proof {
                UnnamedButton()
                UnnamedButton()
            }
        }
        val window = windowOf(isActionable)
        fun unnamed(count: Int) = LeftOut(SpeakableTextPresentCheck::class.java, null, count, "Built to have no name")

        assertFinds(SpeakableTextPresentCheck::class.java, window, unnamed(1))
        runChecks(window, listOf(unnamed(2)))
    }

    @Composable
    private fun Proof(content: @Composable () -> Unit) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(32.dp)) { content() }
        }
    }

    @Composable
    private fun UnnamedButton() {
        IconButton(onClick = {}) { Icon(painterResource(R.drawable.ic_add), contentDescription = null) }
    }

    private fun show(content: @Composable () -> Unit) {
        val snackbar = AppSnackbar()
        compose.setContent {
            PracticingPrayerTheme {
                CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content)
            }
        }
    }

    private fun openSeeded() {
        // A wider window can show two screens at once.
        assumeTrue("Needs a window under 600 dp", compose.activity.resources.configuration.screenWidthDp < 600)
        assertEquals(isNight, compose.activity.resources.configuration.isNightModeActive)
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        val preferences = AppPreferences(
            MemoryStore(
                "OnboardingComplete" to true,
                "OnboardingStep" to "Complete",
                "CollectionsBannerDismissed" to true,
            ),
        )
        opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            authenticator = StubDeviceOwnerAuthenticator(DeviceOwnerAuthOutcome.Success),
        )
        services.notificationAuthorization = FakeNotificationAuthorization()
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }

        val database = checkNotNull(services.database)
        val now = LocalDateTime.now()
        val collection = CollectionStore(database).create(COLLECTION, now).id
        val card = CardMutations(database, preferences).create(CardDraft(CARD, collection), now).id
        val tag = TagStore(database).createTag(TAG, UserColorStore.defaultPaletteHexValues[4], now).id
        val store = PrayerStore(database)
        store.create(PrayerDraft(card, PRAYER, details = DETAILS, tagIds = listOf(tag)), now)
        store.markAnswered(store.create(PrayerDraft(card, ANSWERED), now), now = now)
    }

    private fun startOnHome() {
        openSeeded()
        show { AppShell(services) }
        await(hasContentDescription("Unanswered, 1 prayer"))
    }

    private fun openTab(label: Int) {
        startOnHome()
        click(hasText(string(label)) and isSelectable())
    }

    private fun openCollections() {
        openTab(R.string.cards)
        await(row(COLLECTION))
    }

    private fun openCollection() {
        openCollections()
        click(row(COLLECTION))
        await(cardOnPage(CARD))
    }

    private fun openSettingsPage(title: Int) {
        openTab(R.string.settings)
        click(row(string(title)))
    }

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun row(title: String) = hasText(title) and hasClickAction()

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun click(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
    }

    /** The one window that holds [shown]. */
    private fun windowOf(shown: SemanticsMatcher): RootForTest {
        compose.waitForIdle()
        // A check reads the screen's pixels, which a window that is still opening does not have yet.
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        val windows = compose.onAllNodes(isRoot() and hasAnyDescendant(shown))
        // A check of no window would pass.
        windows.assertCountEquals(1)
        return checkNotNull(windows.fetchSemanticsNodes().single().root)
    }

    private fun checkScreen(shown: SemanticsMatcher, vararg leftOut: LeftOut) {
        val window = windowOf(shown)
        runChecks(window, leftOut.toList())
        assertTargets(window, leftOut.toList())
    }

    // Not tryPerformAccessibilityChecks, which checks every window, the ones under this screen too.
    private fun runChecks(window: RootForTest, leftOut: List<LeftOut>) {
        val allowance = Allowance(leftOut)
        val validator = AccessibilityValidator()
            .setRunChecksFromRootView(true)
            .setThrowExceptionFor(AccessibilityCheckResultType.WARNING)
            .setSuppressingResultMatcher(
                object : BaseMatcher<AccessibilityViewCheckResult>() {
                    override fun matches(actual: Any?): Boolean {
                        val result = actual as AccessibilityViewCheckResult
                        // Only what would fail the test counts against an entry.
                        if (result.type != AccessibilityCheckResultType.ERROR &&
                            result.type != AccessibilityCheckResultType.WARNING
                        ) {
                            return false
                        }
                        val element = result.element?.let { it.contentDescription ?: it.text }?.toString()
                        return allowance.takes(result.sourceCheckClass, element)
                    }

                    override fun describeTo(description: org.hamcrest.Description) {
                        description.appendText("a finding that is left out")
                    }
                },
            )
        val view = (window as ViewRootForTest).view
        compose.runOnUiThread { runCatching { validator.check(view) } }.getOrThrow()
    }

    private fun assertFinds(
        check: Class<out AccessibilityHierarchyCheck>,
        window: RootForTest,
        vararg leftOut: LeftOut,
    ) {
        val failure = assertThrows(AccessibilityViewCheckException::class.java) {
            runChecks(window, leftOut.toList())
        }
        assertTrue(failure.message, failure.results.any { it.sourceCheckClass == check })
    }

    private fun assertTargets(window: RootForTest, leftOut: List<LeftOut>) {
        val allowance = Allowance(leftOut)
        val view = (window as ViewRootForTest).view
        // Only what is inside the window can be touched.
        val inside = Rect(0f, 0f, view.width.toFloat(), view.height.toFloat())
        // Half a pixel under 48 dp, which rounding can take.
        val least = with(compose.density) { 48.dp.roundToPx() } - 0.5f
        val small = compose.onAllNodes(isActionable)
            .fetchSemanticsNodes()
            .filter { it.root === window && !it.boundsInRoot.isEmpty && !it.isCutByScrolling() }
            .map { it to it.touchBoundsInRoot.intersect(inside) }
            .filter { (_, target) -> target.width < least || target.height < least }
            .filterNot { (node, _) -> allowance.takes(TouchTargetSizeCheck::class.java, node.words()) }
            .map { (node, target) -> "${node.words()}: ${target.width} x ${target.height} px" }
        assertEquals("Touch targets under $least px", emptyList<String>(), small)
    }

    private fun SemanticsNode.words(): String? =
        config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
            ?: config.getOrNull(SemanticsProperties.Text)?.joinToString()

    /** Whether a scrolling container cuts the node, which scrolls the rest of it into sight. */
    private fun SemanticsNode.isCutByScrolling(): Boolean =
        (boundsInRoot.width < size.width - 0.5f || boundsInRoot.height < size.height - 0.5f) &&
            generateSequence(parent) { it.parent }.any { SemanticsActions.ScrollBy in it.config }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun themes() = listOf("light", "dark")
    }
}
