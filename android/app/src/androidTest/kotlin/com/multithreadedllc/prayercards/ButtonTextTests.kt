package com.multithreadedllc.prayercards

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.multithreadedllc.prayercards.backup.BackupRestoreContent
import com.multithreadedllc.prayercards.backup.PassphraseSheet
import com.multithreadedllc.prayercards.backup.RestoreGroup
import com.multithreadedllc.prayercards.backup.Use
import com.multithreadedllc.prayercards.cards.CardEditorContent
import com.multithreadedllc.prayercards.cards.CardEditorState
import com.multithreadedllc.prayercards.onboarding.WelcomeSheet
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayers.PrayerDetailContent
import com.multithreadedllc.prayercards.prayers.PrayerDetailState
import com.multithreadedllc.prayercards.prayers.PrayerEditorContent
import com.multithreadedllc.prayercards.prayers.PrayerEditorState
import com.multithreadedllc.prayercards.prayers.PrayerPage
import com.multithreadedllc.prayercards.prayers.QuickAddContent
import com.multithreadedllc.prayercards.prayers.QuickAddEntry
import com.multithreadedllc.prayercards.prayers.QuickAddState
import com.multithreadedllc.prayercards.prayers.QuickAddText
import com.multithreadedllc.prayercards.prayers.QuickAddTo
import com.multithreadedllc.prayercards.prayers.previewPage
import com.multithreadedllc.prayercards.prayers.scrollTo
import com.multithreadedllc.prayercards.prayertime.PrayBar
import com.multithreadedllc.prayercards.prayertime.PrayerSessionActions
import com.multithreadedllc.prayercards.prayertime.PrayerSessionContent
import com.multithreadedllc.prayercards.prayertime.PrayerSessionState
import com.multithreadedllc.prayercards.prayertime.PrayerTimeButton
import com.multithreadedllc.prayercards.prayertime.sampleSessionState
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.ButtonTextStyle
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTypography
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** The words on the 56 dp buttons, which are 16 sp, and those on the other buttons, which are not. */
@RunWith(AndroidJUnit4::class)
class ButtonTextTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private var width by mutableStateOf(360.dp)
    private var fontScale by mutableFloatStateOf(1f)
    private var page by mutableStateOf<@Composable () -> Unit>({})
    private var pageNumber by mutableIntStateOf(0)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val scope = CoroutineScope(SupervisorJob())
    private var services: AppServices? = null

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("ButtonTextTests-${testName.methodName}")

    @After
    fun closeDatabase() {
        scope.cancel()
        services?.database?.close()
        directory.deleteRecursively()
    }

    @Test
    fun theSharedStyleIsTitleMediumAndLeavesTheColorToTheButton() {
        assertEquals(PracticingPrayerTypography.titleMedium, ButtonTextStyle)
        assertEquals(16.sp, ButtonTextStyle.fontSize)
        assertEquals(FontWeight.Medium, ButtonTextStyle.fontWeight)
        assertEquals(Color.Unspecified, ButtonTextStyle.color)
        assertEquals(14.sp, PracticingPrayerTypography.labelLarge.fontSize)
    }

    @Test
    fun homeAPageWithPrayAndWelcomeDrawTheirButtonsAt16() {
        start()

        open {
            Column {
                PrayerTimeButton(onClick = {})
                PrayBar(enabled = true, onPray = {})
            }
        }
        assertButtons(R.string.prayer_time, R.string.pray)

        open { WelcomeSheet(getStarted = {}, skip = {}) }
        assertButtons(R.string.get_started, R.string.skip_tour)
    }

    @Test
    fun quickAddAndAPrayersPageDrawTheirButtonsAt16() {
        start()

        open { QuickAdd() }
        compose.scrollTo("add-prayer")
        assertButtons(R.string.add_prayer)

        open { PrayerDetail(isAnswered = false) }
        assertButtons(R.string.mark_answered, R.string.delete_prayer)

        open { PrayerDetail(isAnswered = true) }
        assertButtons(R.string.mark_active, R.string.delete_prayer)
    }

    @Test
    fun theEditorsDrawTheirButtonsAt16() {
        start()

        open { PrayerEditor(isNew = true) }
        assertButtons(R.string.save_and_add_another)
        open { PrayerEditor(isNew = false) }
        assertButtons(R.string.delete_prayer)

        open { CardEditor(CardEditorState(isNew = true, isRead = true)) }
        assertButtons(R.string.save_and_add_another)
        open { CardEditor(CardEditorState(isNew = false, isRead = true, prayerCount = 0)) }
        assertButtons(R.string.archive_card, R.string.delete_card)
        open { CardEditor(CardEditorState(isNew = false, isRead = true, isArchived = true, prayerCount = 0)) }
        assertButtons(R.string.unarchive_card, R.string.delete_card)
    }

    @Test
    fun backupAndRestoreDrawsItsButtonsAt16BusyOrNot() {
        start()

        listOf(false, true).forEach { isBusy ->
            open {
                BackupRestoreContent(
                    isBusy = isBusy,
                    isRunning = isBusy,
                    onBackUpNow = {},
                    onNavigateUp = {},
                    restoreGroup = { RestoreGroup(isBusy = isBusy, isChecking = isBusy, onRestore = {}) },
                )
            }
            assertButtons(R.string.back_up_now, R.string.restore_from_backup_ellipsis)
        }
        // Both buttons keep their indicator while they work.
        compose.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertCountEquals(2)

        open {
            PassphraseSheet(
                Use.EnterPassphrase,
                TextFieldState(),
                onConfirm = {},
                onClose = {},
                onRestoreWithoutProtected = {},
            )
        }
        assertButtons(R.string.restore_without_protected_cards)
    }

    @Test
    fun prayerTimeDrawsItsButtonsAt16() {
        start()

        open { Session(sampleSessionState(faceIndex = 1).copy(isAuto = true)) }
        assertButtons(R.string.previous, R.string.pause, R.string.next)

        open { Session(sampleSessionState(faceIndex = 1).copy(isAuto = true, isPaused = true)) }
        assertButtons(R.string.resume)

        open { Session(sampleSessionState()) }
        compose.onNode(hasText(string(R.string.previous)) and hasClickAction()).assertIsNotEnabled()
        assertButtons(R.string.previous)

        open { Session(sampleSessionState(faceIndex = 3).copy(shownCardIds = setOf(1, 2, 3))) }
        assertButtons(R.string.done)
    }

    @Test
    fun cantOpenYourPrayersDrawsTryAgainAt16() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        directory.resolve("prayer_app.db").writeBytes(ByteArray(4096) { 0x41 })
        val opened = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = AppPreferences(MemoryStore()),
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
        )
        services = opened
        runBlocking { withTimeout(TIMEOUT_MILLIS) { opened.openIfNeeded().join() } }
        start()

        open { AppShell(opened) }

        assertButtons(R.string.try_again)
    }

    @Test
    fun aDialogsButtonsASegmentAndRetryKeepTheirSize() {
        start()

        open {
            SegmentButtons(
                choices = listOf(R.string.active, R.string.all),
                selected = R.string.active,
                onSelect = {},
                label = { string(it) },
            )
        }
        assertKeptSize(R.string.active)

        open { DetailPage(PrayerPage.Failed("The disk is full")) }
        assertKeptSize(R.string.retry)

        open {
            ConfirmDialog(
                title = "Delete?",
                confirm = DialogAction(string(R.string.delete_card), {}, destructive = true),
                onDismiss = {},
            )
        }
        assertKeptSize(R.string.delete_card)
        assertKeptSize(R.string.cancel)
    }

    @Test
    fun aWordThatFitsAtThe14SpSizeAndNotAt16TakesPauseToItsOwnRow() {
        var density = Density(1f)
        var narrow = 0
        var wide = 0
        start()
        open {
            density = LocalDensity.current
            val measurer = rememberTextMeasurer()
            val word = string(R.string.previous)
            narrow = measurer.measure(word, MaterialTheme.typography.labelLarge, softWrap = false).size.width
            wide = measurer.measure(word, ButtonTextStyle, softWrap = false).size.width
            Session(sampleSessionState(faceIndex = 1).copy(isAuto = true))
        }

        // The room of each of three buttons lies between the two widths, as MoveButtons divides its row.
        val room = (narrow + wide) / 2
        val target = with(density) {
            val margin = width.roundToPx() - (bounds(R.string.next).right - bounds(R.string.previous).left)
            ((room + 8.dp.roundToPx() * 2) * 3 + 8.dp.roundToPx() * 2 + margin).toDp()
        }
        assertTrue("$narrow px and $wide px", narrow < room && room < wide)
        width = target
        compose.waitForIdle()

        val previous = bounds(R.string.previous)
        val pause = bounds(R.string.pause)
        val next = bounds(R.string.next)
        assertTrue("$pause is not above $previous", pause.bottom <= previous.top)
        assertEquals(previous.top, next.top, 1f)
        assertEquals(1, layoutOf(R.string.previous).lineCount)
    }

    @Test
    fun at200PercentNoWordOnTheseButtonsIsCutOrBroken() {
        fontScale = 2f
        start()

        open {
            Column {
                PrayerTimeButton(onClick = {})
                PrayBar(enabled = true, onPray = {})
            }
        }
        assertWhole(R.string.prayer_time, R.string.pray)
        open { WelcomeSheet(getStarted = {}, skip = {}) }
        assertWhole(R.string.get_started, R.string.skip_tour)
        open { QuickAdd() }
        compose.scrollTo("add-prayer")
        assertWhole(R.string.add_prayer)
        open { PrayerDetail(isAnswered = false) }
        assertWhole(R.string.mark_answered, R.string.delete_prayer)
        open { PrayerEditor(isNew = true) }
        assertWhole(R.string.save_and_add_another)
        open { CardEditor(CardEditorState(isNew = false, isRead = true, isArchived = true, prayerCount = 0)) }
        assertWhole(R.string.unarchive_card, R.string.delete_card)
        open {
            BackupRestoreContent(
                isBusy = false,
                isRunning = false,
                onBackUpNow = {},
                onNavigateUp = {},
                restoreGroup = { RestoreGroup(isBusy = false, isChecking = false, onRestore = {}) },
            )
        }
        assertWhole(R.string.back_up_now, R.string.restore_from_backup_ellipsis)
        open { Session(sampleSessionState(faceIndex = 1).copy(isAuto = true)) }
        assertWhole(R.string.previous, R.string.pause, R.string.next)
        open { Session(sampleSessionState(faceIndex = 3).copy(shownCardIds = setOf(1, 2, 3))) }
        assertWhole(R.string.done)
        // A dialog's window takes no forced font scale, so this one takes it from its context.
        open {
            WithFontScale(2f) {
                PracticingPrayerTheme(darkTheme = false) {
                    PassphraseSheet(
                        Use.EnterPassphrase,
                        TextFieldState(),
                        onConfirm = {},
                        onClose = {},
                        onRestoreWithoutProtected = {},
                    )
                }
            }
        }
        assertWhole(R.string.restore_without_protected_cards)
    }

    private fun start() = compose.setContent {
        DeviceConfigurationOverride(
            DeviceConfigurationOverride.ForcedSize(DpSize(width, 800.dp)) then
                DeviceConfigurationOverride.FontScale(fontScale),
        ) {
            PracticingPrayerTheme(darkTheme = false) {
                Surface(Modifier.fillMaxSize()) { key(pageNumber) { page() } }
            }
        }
    }

    private fun open(content: @Composable () -> Unit) {
        compose.runOnIdle {
            page = content
            pageNumber++
        }
        compose.waitForIdle()
    }

    private fun string(id: Int) = instrumentation.targetContext.getString(id)

    private fun bounds(label: Int) =
        compose.onNode(hasText(string(label)) and hasClickAction()).fetchSemanticsNode().boundsInRoot

    private fun layoutOf(label: Int): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(string(label), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        return layouts.single()
    }

    private fun assertButtons(vararg labels: Int) = labels.forEach {
        val style = layoutOf(it).layoutInput.style
        assertEquals(string(it), 16.sp, style.fontSize)
        assertEquals(string(it), FontWeight.Medium, style.fontWeight)
    }

    private fun assertKeptSize(label: Int) =
        assertEquals(string(label), 14.sp, layoutOf(label).layoutInput.style.fontSize)

    private fun assertWhole(vararg labels: Int) = labels.forEach {
        val text = string(it)
        val layout = layoutOf(it)
        assertEquals(text, 2f, layout.layoutInput.density.fontScale, 0f)
        assertUncut(text, layout)
        (0 until layout.lineCount - 1).forEach { line ->
            val end = layout.getLineEnd(line)
            assertTrue("$text breaks inside a word", text[end - 1].isWhitespace() || text[end].isWhitespace())
        }
    }

    @Composable
    private fun Session(state: PrayerSessionState) =
        PrayerSessionContent(state, PrayerSessionActions(), windowWidth = width)

    @Composable
    private fun QuickAdd() = QuickAddContent(
        title = "Quick Add",
        state = QuickAddState(
            addTo = QuickAddTo.ExistingCard,
            entries = listOf(QuickAddEntry(0, "Typed")),
            startingEntries = listOf(QuickAddText(0, "", "")),
            preselectsSystemCard = true,
        ),
        cardTitle = TextFieldState(),
        onAddToChange = {},
        onCollectionChange = {},
        onPickCard = {},
        onAddPrayer = {},
        onRemovePrayer = {},
        onSave = {},
        onDismissSaveFailure = {},
        onDismissReadFailure = {},
        onClose = {},
    )

    @Composable
    private fun PrayerDetail(isAnswered: Boolean) =
        DetailPage(previewPage.copy(prayer = previewPage.prayer.copy(isAnswered = isAnswered)))

    @Composable
    private fun DetailPage(page: PrayerPage) = PrayerDetailContent(
        state = PrayerDetailState(page),
        isAskingDelete = false,
        onAskingDeleteChange = {},
        onNavigateUp = {},
        onEdit = {},
        onOpenCard = {},
        onOpenTag = {},
        onMarkAnswered = {},
        onMarkActive = {},
        onDelete = {},
        onErrorShown = {},
    )

    @Composable
    private fun PrayerEditor(isNew: Boolean) = PrayerEditorContent(
        state = PrayerEditorState(answeredOn = LocalDate.of(2026, 3, 9)),
        title = TextFieldState("Typed"),
        details = TextFieldState(),
        isNew = isNew,
        onPickCard = {},
        onPickTags = {},
        onAnsweredChange = {},
        onAnsweredOnChange = {},
        onReminderChange = {},
        onSave = {},
        onSaveAndAddAnother = {},
        onDelete = {},
        onDismissRefusal = {},
        onDismissFailure = {},
        onClose = {},
    )

    @Composable
    private fun CardEditor(state: CardEditorState) = CardEditorContent(
        state = state,
        title = TextFieldState("Typed"),
        onCollectionChange = {},
        onProtectionChange = {},
        onSave = {},
        onSaveAndAddAnother = {},
        onArchive = {},
        onUnarchive = {},
        onDelete = {},
        onDismissFailure = {},
        onClose = {},
    )
}
