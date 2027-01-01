package com.multithreadedllc.prayercards.settings

import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.then
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.BuildConfig
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.SettingsRoute
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val PRIVACY_URL = "https://practicingprayerapp.com/privacy"
private const val WEBSITE_URL = "https://practicingprayerapp.com"

/** An entry as 1.7.2 wrote it. */
private const val OLDER_ENTRY = "[2026-01-01 10:00:00] [Crash] IOException: x\n   at A.B()\n---\n"

/** Each test has a log in a folder of its own, so none reads or changes the app's log. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AboutViewTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val authority = "${context.packageName}.diagnostics"
    private val folder by lazy { context.cacheDir.resolve("AboutViewTests-${testName.methodName}") }
    private val log by lazy { DiagnosticLog(folder) }
    private val sharedCopy = context.cacheDir.resolve("diagnostics/diagnostics.log")

    private val opened = mutableListOf<String>()
    private var nothingOpensLinks = false
    private val started = CopyOnWriteArrayList<Intent>()
    private var otherCacheDir: File? = null
    private lateinit var navigator: Navigator

    private val uriHandler = object : UriHandler {
        override fun openUri(uri: String) {
            if (nothingOpensLinks) throw IllegalArgumentException("Can't open $uri.")
            opened += uri
        }
    }

    @Before
    fun makeTheFolder() {
        folder.deleteRecursively()
        folder.mkdirs()
        sharedCopy.delete()
    }

    @After
    fun removeTheFolder() {
        folder.deleteRecursively()
        sharedCopy.delete()
    }

    /** Records what the page starts, in place of the system's share sheet. */
    private fun recording(base: Context) = object : ContextWrapper(base) {
        override fun startActivity(intent: Intent) {
            started += intent
        }

        override fun getCacheDir(): File = otherCacheDir ?: super.getCacheDir()
    }

    private fun EntryProviderScope<NavKey>.screens(navigator: Navigator) {
        entry<SettingsRoute.About> {
            CompositionLocalProvider(
                LocalContext provides recording(LocalContext.current),
                LocalUriHandler provides uriHandler,
            ) {
                AboutView(log, onNavigateUp = navigator::goBack)
            }
        }
    }

    private var isDark by mutableStateOf(false)

    @Composable
    private fun Shell() {
        PracticingPrayerTheme(darkTheme = isDark) {
            AppShell(
                phase = AppServices.Phase.Open,
                databaseGeneration = 0,
                onTryAgain = {},
                entries = { current ->
                    navigator = current
                    screens(current)
                },
            )
        }
    }

    private fun openAbout() {
        compose.runOnIdle { navigator.open(SettingsRoute.About) }
        compose.waitForIdle()
    }

    private fun setAbout(override: DeviceConfigurationOverride? = null) {
        compose.setContent {
            if (override == null) Shell() else DeviceConfigurationOverride(override) { Shell() }
        }
        openAbout()
    }

    private fun string(id: Int, vararg arguments: Any) = compose.activity.getString(id, *arguments)

    private fun row(id: Int) = compose.onNodeWithText(string(id))

    private fun sendRow() = hasText(string(R.string.send_diagnostic_info))

    private fun scrollTo(id: Int) =
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(string(id)))

    private fun returnToTheForeground() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    }

    private fun awaitSendRow() = compose.waitUntilExactlyOneExists(sendRow(), TIMEOUT_MILLIS)

    private fun awaitNoSendRow() = compose.waitUntilDoesNotExist(sendRow(), TIMEOUT_MILLIS)

    private fun assertOneButton(id: Int) = row(id)
        .assertIsDisplayed()
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        .assertHeightIsAtLeast(56.dp)

    @Test
    fun theHeaderIsOneItemWithTheInstalledVersion() {
        setAbout()

        row(R.string.about).assertIsDisplayed()
        compose.onNodeWithContentDescription(string(R.string.navigate_up)).assertIsDisplayed()
        val name = string(R.string.app_name)
        val lines = listOf(
            name,
            string(R.string.version_and_build, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toString()),
            string(R.string.about_description),
        )
        compose.onNodeWithText(name)
            .assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Text, lines.map(::AnnotatedString)))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
        val title = compose.onNodeWithText(name, useUnmergedTree = true).fetchSemanticsNode()
        val page = compose.onNodeWithTag("shell-content").fetchSemanticsNode().boundsInRoot
        assertEquals(page.center.x, title.boundsInRoot.center.x, 2f)
    }

    @Test
    fun navigateUpAndSystemBackReturnToSettings() {
        compose.setContent { Shell() }
        compose.onNode(hasText(string(R.string.settings)) and isSelectable()).performClick()
        val aboutBar = hasContentDescription(string(R.string.navigate_up))
        val settingsTitle = hasText(string(R.string.settings)) and !isSelectable()

        openAbout()
        compose.onNode(aboutBar).performClick()
        compose.onNode(aboutBar).assertDoesNotExist()
        compose.onNode(settingsTitle).assertIsDisplayed()

        openAbout()
        compose.onNode(aboutBar).assertIsDisplayed()
        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        compose.onNode(aboutBar).assertDoesNotExist()
        compose.onNode(settingsTitle).assertIsDisplayed()
        compose.onNode(hasText(string(R.string.settings)) and isSelectable()).assertIsSelected()
    }

    @Test
    fun eachLinkRowOpensItsAddress() {
        setAbout()

        assertOneButton(R.string.privacy_policy).performClick()
        compose.runOnIdle { assertEquals(listOf(PRIVACY_URL), opened) }
        assertOneButton(R.string.website).performClick()
        compose.runOnIdle { assertEquals(listOf(PRIVACY_URL, WEBSITE_URL), opened) }
    }

    @Test
    fun aLinkThatNothingCanOpenLeavesAboutAsItIs() {
        nothingOpensLinks = true
        setAbout()

        row(R.string.privacy_policy).performClick()
        row(R.string.website).performClick()

        row(R.string.about).assertIsDisplayed()
        row(R.string.privacy_policy).assertIsDisplayed()
        row(R.string.website).assertIsDisplayed()
    }

    @Test
    fun theSendRowShowsOnlyWhileTheLogHasEntries() {
        setAbout()
        compose.onNode(sendRow()).assertDoesNotExist()

        log.file.writeText(OLDER_ENTRY)
        returnToTheForeground()
        awaitSendRow()
        assertOneButton(R.string.send_diagnostic_info)

        log.file.delete()
        returnToTheForeground()
        awaitNoSendRow()

        log.file.writeText(OLDER_ENTRY)
        returnToTheForeground()
        awaitSendRow()
        log.file.writeText("")
        returnToTheForeground()
        awaitNoSendRow()

        log.file.writeText(OLDER_ENTRY)
        returnToTheForeground()
        awaitSendRow()
        assertTrue(log.file.setReadable(false, false))
        returnToTheForeground()
        awaitNoSendRow()
    }

    @Test
    fun openingThePageTrimsTheLog() {
        log.file.writeText((1..101).joinToString("") { "[Entry$it]\nline\n---\n" })
        setAbout()

        awaitSendRow()

        assertTrue(log.file.readText().startsWith("[Entry2]\n"))
    }

    @Test
    fun aTapSharesACopyOfTheLogForReadingOnly() {
        log.file.writeText(OLDER_ENTRY)
        setAbout()
        awaitSendRow()

        row(R.string.send_diagnostic_info).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { started.isNotEmpty() }

        val chooser = started.single()
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = checkNotNull(chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("text/plain", send.type)
        assertEquals("Diagnostic Log", send.getStringExtra(Intent.EXTRA_TITLE))
        val address = Uri.parse("content://$authority/diagnostics/diagnostics.log")
        @Suppress("DEPRECATION")
        assertEquals(address, send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        val clip: ClipData = checkNotNull(send.clipData)
        assertEquals(address, clip.getItemAt(0).uri)
        val grants = Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, send.flags and grants)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, chooser.flags and grants)

        val shared = checkNotNull(context.contentResolver.openInputStream(address))
        assertEquals(OLDER_ENTRY, shared.use { it.reader().readText() })
        context.contentResolver.query(address, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)!!.use {
            assertTrue(it.moveToFirst())
            assertEquals("diagnostics.log", it.getString(0))
        }
    }

    @Test
    fun aLogThatCannotBeCopiedOpensNoShareSheet() {
        log.file.writeText(OLDER_ENTRY)
        setAbout()
        awaitSendRow()

        // A file where the cache folder belongs, so that no folder can be made in it.
        otherCacheDir = folder.resolve("not-a-folder").apply { writeText("") }
        row(R.string.send_diagnostic_info).performClick()
        compose.waitForIdle()
        row(R.string.send_diagnostic_info).assertIsDisplayed()
        row(R.string.about).assertIsDisplayed()

        // The next tap, which can copy, opens the only share sheet.
        otherCacheDir = null
        returnToTheForeground()
        row(R.string.send_diagnostic_info).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { started.isNotEmpty() }
        compose.waitForIdle()
        assertEquals(1, started.size)
    }

    @Test
    fun theProviderIsPrivateAndGivesNoAddressForAnyOtherFile() {
        val provider = context.packageManager.resolveContentProvider(authority, 0)
        assertNotNull(provider)
        assertFalse(provider!!.exported)
        assertTrue(provider.grantUriPermissions)

        assertNotNull(FileProvider.getUriForFile(context, authority, sharedCopy))
        val others = listOf(
            context.filesDir.resolve("prayer_app.db"),
            context.getDatabasePath("prayer_app.db"),
            context.filesDir.resolve("diagnostics.log"),
            context.cacheDir.resolve("other.log"),
            context.cacheDir.resolve("diagnostics/../other.log"),
        )
        for (other in others) {
            assertThrows("$other", IllegalArgumentException::class.java) {
                FileProvider.getUriForFile(context, authority, other)
            }
        }
        assertThrows(SecurityException::class.java) {
            context.contentResolver.openInputStream(
                Uri.parse("content://$authority/diagnostics/..%2F..%2Ffiles%2Fprayer_app.db"),
            )
        }
    }

    @Test
    fun aWideWindowKeepsTheContent600dpWideAndCentered() {
        setAbout(DeviceConfigurationOverride.WindowSize(DpSize(900.dp, 700.dp)))

        val privacy = row(R.string.privacy_policy).fetchSemanticsNode()
        // Not the navigation rail of a wide device, which scrolls too.
        val screen = compose.onNode(hasScrollAction() and !hasTestTag("navigation-rail")).fetchSemanticsNode()
        val widest = with(privacy.layoutInfo.density) { 600.dp.roundToPx() }
        assertEquals(widest.toFloat(), privacy.size.width.toFloat(), 1f)
        assertEquals(screen.boundsInRoot.center.x, privacy.boundsInRoot.center.x, 1f)
    }

    private fun assertWrapsInFull(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertFalse(text, layout.didOverflowHeight)
        (0 until layout.lineCount).forEach { line ->
            assertFalse(text, layout.isLineEllipsized(line))
            val width = layout.getLineRight(line) - layout.getLineLeft(line)
            assertTrue("$text: $width px in ${layout.size.width}", width <= layout.size.width + 1f)
        }
        assertEquals(text, text.length, layout.getLineEnd(layout.lineCount - 1))
    }

    @Test
    fun atTheLargestTextEveryLineWrapsInFullAndTheLastRowScrollsIntoView() {
        log.file.writeText(OLDER_ENTRY)
        setAbout(
            DeviceConfigurationOverride.WindowSize(DpSize(320.dp, 480.dp)) then
                DeviceConfigurationOverride.FontScale(2f),
        )
        compose.waitUntil(TIMEOUT_MILLIS) {
            runCatching { scrollTo(R.string.send_diagnostic_info) }.isSuccess
        }

        listOf(false, true).forEach { dark ->
            compose.runOnIdle { isDark = dark }
            assertWrapsInFull(string(R.string.about))
            scrollTo(R.string.app_name)
            listOf(
                string(R.string.app_name),
                string(R.string.version_and_build, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toString()),
                string(R.string.about_description),
            ).forEach(::assertWrapsInFull)
            listOf(R.string.privacy_policy, R.string.website, R.string.send_diagnostic_info).forEach { title ->
                scrollTo(title)
                assertWrapsInFull(string(title))
            }

            compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
            compose.waitForIdle()
            val last = row(R.string.send_diagnostic_info).assertIsDisplayed().fetchSemanticsNode()
            val page = compose.onNodeWithTag("shell-content").fetchSemanticsNode().boundsInRoot
            assertTrue(last.positionInRoot.y + last.size.height <= page.bottom + 1f)
        }
    }

    @Test
    fun atTheLargestTextInAShortWindowEveryRowIsReachedAndTheScrollSurvives() {
        log.file.writeText(OLDER_ENTRY)
        var size by mutableStateOf(DpSize(320.dp, 480.dp))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.WindowSize(size) then DeviceConfigurationOverride.FontScale(2f),
            ) { Shell() }
        }
        openAbout()
        // The page is shorter than the send row's place, so the row is found by scrolling to it.
        compose.waitUntil(TIMEOUT_MILLIS) {
            runCatching { scrollTo(R.string.send_diagnostic_info) }.isSuccess
        }
        row(R.string.send_diagnostic_info).assertIsDisplayed()

        compose.runOnIdle { size = DpSize(360.dp, 480.dp) }
        compose.waitForIdle()
        row(R.string.send_diagnostic_info).assertIsDisplayed()

        restoration.emulateSavedInstanceStateRestore()
        row(R.string.send_diagnostic_info).assertIsDisplayed()

        scrollTo(R.string.website)
        row(R.string.website).assertIsDisplayed()
        scrollTo(R.string.privacy_policy)
        row(R.string.privacy_policy).assertIsDisplayed()
    }

    private companion object {
        const val TIMEOUT_MILLIS = 10_000L
    }
}
