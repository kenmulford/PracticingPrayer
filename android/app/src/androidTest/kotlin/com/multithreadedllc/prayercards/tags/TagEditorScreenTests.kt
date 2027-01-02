package com.multithreadedllc.prayercards.tags

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.AppTab
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.EditorRoute
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.ListContentState
import com.multithreadedllc.prayercards.ListScaffold
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.Navigator
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PhoneWindowRule
import com.multithreadedllc.prayercards.WithFontScale
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.imeHeight
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerRequestRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerTagRecord
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.tapOutside
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TagEditorScreenTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val snackbar = AppSnackbar()
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private lateinit var services: AppServices
    private lateinit var navigator: Navigator

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("TagEditorScreenTests-${testName.methodName}")

    private val database: PrayerDatabase
        get() = checkNotNull(services.database)

    private val app: @Composable () -> Unit = {
        CompositionLocalProvider(LocalAppSnackbar provides snackbar) {
            PracticingPrayerTheme {
                AppShell(
                    phase = AppServices.Phase.Open,
                    databaseGeneration = 0,
                    onTryAgain = {},
                    entries = { current ->
                        navigator = current
                        entry(AppTab.Home) {
                            ListScaffold(state = ListContentState.Empty(title = HOME)) {}
                        }
                        tagEditorEntry(services, current)
                    },
                )
            }
        }
    }

    @Before
    fun openDatabase() {
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())
        services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
        )
        runBlocking { withTimeout(TIMEOUT) { services.open().join() } }
    }

    @After
    fun closeDatabase() {
        scope.cancel()
        services.database?.close()
        directory.deleteRecursively()
    }

    @Test
    fun aNewTagIsStoredUnderItsTrimmedNameWithTheChosenColor() {
        show()
        open(null)

        compose.onNodeWithText(NEW).assertIsDisplayed()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertDoesNotExist()
        swatch("Red").assertIsSelected()
        type("  Neighbors  ")
        swatch("Blue").performClick()
        swatch("Blue").assertIsSelected()
        swatch("Red").assertIsNotSelected()
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(NEW), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(SAVED), TIMEOUT)
        assertEquals(BLUE, stored("Neighbors")?.color)
    }

    @Test
    fun anExistingTagIsRenamed() {
        val id = tag("Renamed by the editor test", BLUE.lowercase())
        show()
        open(id)

        compose.onNodeWithText(EDIT).assertIsDisplayed()
        assertEquals("Renamed by the editor test", fieldText())
        swatch("Blue").assertIsSelected()
        type("Name after the editor test")
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText(SAVED), TIMEOUT)
        val saved = storedById(id)
        assertEquals("Name after the editor test", saved?.name)
        assertEquals(BLUE.lowercase(), saved?.color)
    }

    @Test
    fun anExistingTagIsRecolored() {
        val id = tag("Recolored by the editor test", BLUE)
        show()
        open(id)

        swatch("Teal").performClick()
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals(UserColorStore.defaultPaletteHexValues[3], storedById(id)?.color)
        assertEquals("Recolored by the editor test", storedById(id)?.name)
    }

    @Test
    fun deletingATagRemovesItAndItsLinksAndKeepsThePrayer() {
        val id = tag("Deleted by the editor test", BLUE)
        val boxId = CollectionStore(database).create("Tag editor test collection", now).id
        val cardId = CardMutations(database, preferences)
            .create(CardDraft("Tag editor test card", boxId, CardProtectionMode.Unprotected), now).id
        val prayerId = PrayerStore(database).create(PrayerDraft(cardId, "Healing", tagIds = listOf(id)), now)
        assertEquals(1, links(id))
        show()
        open(id)
        // An edit that was not saved goes with the tag, with no question about it.
        type("Changed")

        askToDelete()
        compose.onNodeWithText("Delete “Deleted by the editor test”?").assertIsDisplayed()
        confirmDelete()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasText("Tag deleted"), TIMEOUT)
        compose.onNodeWithText(DISCARD).assertDoesNotExist()
        assertNull(storedById(id))
        assertEquals(0, links(id))
        assertNotNull(database.read { PrayerRequestRecord.fetch(it, prayerId) })
    }

    @Test
    fun cancelBackAndATapOutsideDeleteNothing() {
        val id = tag("Kept by the editor test", BLUE)
        show()
        open(id)

        listOf<() -> Unit>(
            { compose.onNodeWithText("Cancel").performClick() },
            { back() },
            { compose.tapOutside() },
        ).forEach { leave ->
            askToDelete()
            leave()
            compose.waitUntilDoesNotExist(hasText(REMOVED), TIMEOUT)
            compose.onNodeWithText(EDIT).assertIsDisplayed()
        }

        assertNotNull(storedById(id))
    }

    @Test
    fun saveIsOffForABlankName() {
        show()
        open(null)

        type("   ")
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        type("Named by the editor test")
        compose.onNodeWithText(SAVE).assertIsEnabled()
    }

    @Test
    fun theSystemTagCannotBeRenamedOrDeletedButTakesAColor() {
        val id = checkNotNull(TagStore(database).recentlyNotifiedTagId())
        show()
        open(id)

        assertEquals(TagStore.recentlyNotifiedName, fieldText())
        compose.onNode(hasText(TagStore.recentlyNotifiedName)).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertDoesNotExist()
        compose.onNodeWithText(SAVE).assertIsEnabled()
        swatch("Teal").performClick()
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals(UserColorStore.defaultPaletteHexValues[3], storedById(id)?.color)
        assertEquals(TagStore.recentlyNotifiedName, storedById(id)?.name)
    }

    @Test
    fun theSystemTagsNoteIsItsNameFieldsSupportingText() {
        val id = checkNotNull(TagStore(database).recentlyNotifiedTagId())
        show()
        open(id)

        compose.onNode(hasText(SYSTEM) and hasText(NOTE)).assertIsNotEnabled()
        compose.onNodeWithText("System").assertDoesNotExist()
    }

    @Test
    fun theSystemTagsNoteIsNotFadedWithItsDisabledField() {
        var muted = Color.Unspecified
        compose.setContent {
            PracticingPrayerTheme {
                muted = MaterialTheme.colorScheme.onSurfaceVariant
                Editor(read(SYSTEM).copy(isSystem = true))
            }
        }

        val pixels = compose.onNodeWithText(NOTE, useUnmergedTree = true).captureToImage().toPixelMap()

        val drawn = (0 until pixels.width).any { x ->
            (0 until pixels.height).any { y ->
                val pixel = pixels[x, y]
                listOf(pixel.red - muted.red, pixel.green - muted.green, pixel.blue - muted.blue)
                    .all { abs(it) <= 2f / 255f }
            }
        }
        assertTrue("the note is not drawn in $muted", drawn)
    }

    @Test
    fun aNewTagAnOrdinaryTagAndATagBeingReadShowNoNote() {
        var state by mutableStateOf(TagEditorState(isNew = false))
        compose.setContent { PracticingPrayerTheme { Editor(state) } }

        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText(NOTE).assertDoesNotExist()
        listOf(TagEditorState(isNew = true, isRead = true), read("Church")).forEach {
            state = it
            compose.onNode(hasSetTextAction()).assertIsDisplayed()
            compose.onNodeWithText(NOTE, useUnmergedTree = true).assertDoesNotExist()
        }
    }

    @Test
    fun theDeleteTagButtonIsCentered() {
        showContent(read("Centered"))

        val button = compose.onNodeWithText(DELETE).performScrollTo().fetchSemanticsNode().boundsInRoot

        assertEquals(compose.onRoot().fetchSemanticsNode().boundsInRoot.center.x, button.center.x, 1f)
    }

    @Test
    fun atLargeTextTheNameAndHexLabelsStandAboveTheirFields() {
        showEditorAndColorDialog(fontScale = 1.65f)

        listOf("Name", "Hex").forEach { label ->
            assertTrue("$label is not above its field", labelInset(label) < 8.dp)
        }
    }

    @Test
    fun belowLargeTextTheNameAndHexLabelsStayOnTheOutline() {
        showEditorAndColorDialog(fontScale = 1.5f)

        listOf("Name", "Hex").forEach { label ->
            assertTrue("$label is not on its outline", labelInset(label) >= 12.dp)
        }
    }

    @Test
    fun aNameInUseShowsItsMessageAndKeepsTheEntry() {
        tag("Taken in the editor test", BLUE)
        show()
        open(null)

        type("Taken in the editor test")
        swatch("Pink").performClick()
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilAtLeastOneExists(hasText("Duplicate Tag Name"), TIMEOUT)
        compose.onNodeWithText(
            "A tag named 'Taken in the editor test' already exists. Please choose a different name.",
        ).assertIsDisplayed()
        compose.onNodeWithText(OK).performClick()
        compose.onNodeWithText("Duplicate Tag Name").assertDoesNotExist()
        assertEquals("Taken in the editor test", fieldText())
        swatch("Pink").assertIsSelected()
        compose.onNodeWithText(SAVE).assertIsEnabled()
    }

    @Test
    fun aStoredColorThatIsNoSwatchChoosesNoneAndIsKept() {
        val id = tag("Off palette in the editor test", "#0000FF")
        show()
        open(id)

        UserColorStore.defaultPaletteHexValues.indices.forEach { swatch(NAMES[it]).assertIsNotSelected() }
        type("Still off palette in the editor test")
        compose.onNodeWithText(SAVE).performClick()

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals("#0000FF", storedById(id)?.color)
    }

    @Test
    fun aSwatchIsARadioButtonOfAtLeast48DpNamedByItsColor() {
        UserColorStore(database).saveColor("#112233", now)
        show()
        open(null)

        (NAMES + "Dark Blue").forEach { name ->
            swatch(name)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }
    }

    @Test
    fun aTagThatIsGoneClosesTheEditor() {
        show()

        open(Long.MAX_VALUE, waitForField = false)

        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        compose.onNodeWithText(HOME).assertIsDisplayed()
    }

    @Test
    fun theEntryAndTheDeleteQuestionSurviveRecreation() {
        val id = tag("Recreated in the editor test", BLUE)
        show()
        open(id)
        type("Changed")
        swatch("Pink").performClick()
        askToDelete()

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText(REMOVED), TIMEOUT)
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntilDoesNotExist(hasText(REMOVED), TIMEOUT)
        assertEquals("Changed", fieldText())
        swatch("Pink").assertIsSelected()
        close()
        compose.onNodeWithText(DISCARD).assertIsDisplayed()
        assertEquals("Recreated in the editor test", storedById(id)?.name)
    }

    @Test
    fun theEditorShowsASpinnerWhileItReads() {
        showContent(TagEditorState(isNew = false))

        compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).assertIsDisplayed()
        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertDoesNotExist()
    }

    @Test
    fun aFailedSaveShowsTheErrorsOwnMessage() {
        showContent(read("Failed save").copy(error = TagEditorError.SaveFailed("The disk is full")))

        compose.onNodeWithText("Couldn't Save").assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
        compose.onNodeWithText(OK).assertIsDisplayed()
    }

    @Test
    fun aFailedDeleteShowsTheErrorsOwnMessage() {
        showContent(read("Failed delete").copy(error = TagEditorError.DeleteFailed("The disk is full")))

        compose.onNodeWithText("Couldn't Delete").assertIsDisplayed()
        compose.onNodeWithText("The disk is full").assertIsDisplayed()
    }

    @Test
    fun controlsAreOffWhileASaveOrADeleteRuns() {
        showContent(read("Busy").copy(isDeleting = true))

        compose.onNodeWithText(SAVE).assertIsNotEnabled()
        compose.onNodeWithText(DELETE).assertIsNotEnabled()
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeEveryControlCanBeReached() {
        val name = "Neighbors and friends who asked the editor test to keep praying"
        val id = tag(name, BLUE)
        show()
        open(id)
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
        assertTrue("the name wraps", layouts.single().lineCount > 1)
        compose.assertOnScreen(compose.onNodeWithContentDescription("Close"))
        compose.assertOnScreen(compose.onNodeWithText(SAVE))
        NAMES.forEach {
            swatch(it).performScrollTo()
            compose.assertOnScreen(swatch(it))
        }

        compose.onNodeWithText(DELETE).performScrollTo()
        compose.assertOnScreen(compose.onNodeWithText(DELETE))
    }

    @Test
    fun theCustomControlOpensTheDialogOnTheFirstColorAndOkIsOffForAnInvalidHex() {
        show()
        open(null)

        custom()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertIsNotSelected()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        openCustom()

        assertEquals("B84040", hexText())
        compose.onNodeWithText(OK).assertIsEnabled()
        compose.onNodeWithContentDescription("Hue").assertIsDisplayed()
        compose.onNodeWithText(SHADE).assertIsDisplayed()
        compose.onNodeWithContentDescription("Saturation").assertIsDisplayed()
        compose.onNodeWithContentDescription("Brightness").assertIsDisplayed()

        typeHex("#12ab")
        assertEquals("12ab", hexText())
        compose.onNodeWithText(OK).assertIsNotEnabled()
        hexField().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))

        typeHex("#12ab3f")
        assertEquals("12ab3f", hexText())
        compose.onNodeWithText(OK).assertIsEnabled()
        hexField().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
    }

    @Test
    fun aSavedColorIsTheLastSwatchAndChosen() {
        show()
        open(null)

        openCustom()
        typeHex("5a1f8c")
        compose.onNodeWithText(OK).performClick()

        compose.waitUntilDoesNotExist(hasText(SHADE), TIMEOUT)
        compose.waitUntilAtLeastOneExists(hasTestTag("#5A1F8C"), TIMEOUT)
        compose.onNodeWithTag("#5A1F8C").assertIsSelected()
        swatch("Red").assertIsNotSelected()
        custom().assertIsNotSelected()
        assertEquals("#5A1F8C", colors().last())
    }

    @Test
    fun cancelBackAndATapOutsideTheDialogSaveNoColor() {
        show()
        open(null)
        val before = colors()

        listOf<() -> Unit>(
            { compose.onNodeWithText("Cancel").performClick() },
            { back() },
            { compose.tapOutside() },
        ).forEach { leave ->
            openCustom()
            typeHex("3C6E71")
            leave()
            compose.waitUntilDoesNotExist(hasText(SHADE), TIMEOUT)
        }

        assertEquals(before, colors())
        swatch("Red").assertIsSelected()
    }

    @Test
    fun arrowKeysAndTheAdjustActionChangeEachSlider() {
        show()
        open(null)
        openCustom()

        compose.onNodeWithContentDescription("Hue").requestFocus().performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        assertEquals("B84740", hexText())

        listOf("Saturation", "Brightness").forEach { name ->
            val before = hexText()
            compose.onNodeWithContentDescription(name).requestFocus().performKeyInput { pressKey(Key.DirectionRight) }
            compose.waitForIdle()
            assertTrue("$name by key", hexText() != before)
        }

        listOf("Hue" to 180f, "Saturation" to 0.25f, "Brightness" to 0.5f).forEach { (name, value) ->
            val before = hexText()
            compose.onNodeWithContentDescription(name)
                .performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
            compose.waitForIdle()
            assertTrue("$name by the adjust action", hexText() != before)
        }
    }

    @Test
    fun aTypedColorMovesTheSlidersAndAMovedSliderIsNotReadBackFromTheText() {
        show()
        open(null)
        openCustom()

        typeHex("#0000ff")
        assertEquals("0000ff", hexText())
        assertEquals(240f, slider("Hue"), 0.01f)
        assertEquals(1f, slider("Saturation"), 0.01f)
        assertEquals(1f, slider("Brightness"), 0.01f)

        typeHex("B84040")
        // A hue that six hex digits cannot hold, so that reading the text back would move the slider.
        compose.onNodeWithContentDescription("Hue")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(101.3f) }
        compose.waitForIdle()

        assertEquals("65B840", hexText())
        assertEquals(101.3f, slider("Hue"), 0.01f)
    }

    @Test
    fun anUnfinishedHexOutlivesARebuiltActivity() {
        show()
        open(null)
        openCustom()
        typeHex("12ab")

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText(SHADE), TIMEOUT)
        assertEquals("12ab", hexText())
        compose.onNodeWithText(OK).assertIsNotEnabled()
    }

    @Test
    fun theColorDialogStandsAboveTheKeyboardAndATapBesideItSavesNoColor() = assertStandsAboveTheKeyboard()

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeTheColorDialogStandsAboveTheKeyboard() = assertStandsAboveTheKeyboard()

    @Test
    fun aTapOnTheColorDialogsCardKeepsItOpen() {
        show()
        open(null)
        openCustom()

        compose.onNodeWithText("Custom").performTouchInput { click() }
        compose.waitForIdle()

        compose.onNodeWithText(SHADE).assertIsDisplayed()
    }

    @Test
    fun theColorDialogStaysWithItsButtonsOffWhileItsColorIsSaved() {
        var dismissals = 0
        compose.setContent {
            PracticingPrayerTheme {
                CustomColorDialog(startHex = RED, isSaving = true, onConfirm = {}, onDismiss = { dismissals++ })
            }
        }

        compose.onNodeWithText(OK).assertIsNotEnabled()
        compose.onNodeWithText("Cancel").assertIsNotEnabled()
        back()
        compose.tapOutside()

        compose.onNodeWithText(SHADE).assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, dismissals) }
    }

    @Test
    fun aColorOutsideTheSwatchesShowsOnTheChosenCustomControl() {
        val id = tag("Custom color in the editor test", "#0A7E8C")
        show()
        open(id)

        custom().assertIsSelected()
        openCustom()
        assertEquals("0A7E8C", hexText())
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntilDoesNotExist(hasText(SHADE), TIMEOUT)

        swatch("Teal").performClick()
        custom().assertIsNotSelected()
    }

    @Test
    fun aColorThatCannotBeReadLeavesTheCustomControlUnchosen() {
        val id = tag("Unread color in the editor test", "not a color")
        show()
        open(id)

        custom().assertIsNotSelected()
        openCustom()

        assertEquals("B84040", hexText())
    }

    @Test
    fun aLongPressOpensTheMenuOfACustomSwatchAlone() {
        saveColor("#7B2D43")
        show()
        open(null)
        val swatch = compose.onNodeWithTag("#7B2D43")
        swatch.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        assertEquals(
            listOf(DELETE_COLOR),
            swatch.fetchSemanticsNode().config[SemanticsActions.CustomActions].map { it.label },
        )

        listOf<() -> Unit>({ back() }, { compose.tapOutside() }).forEach { leave ->
            swatch.performScrollTo().performTouchInput { longClick() }
            compose.waitUntilAtLeastOneExists(hasText(DELETE_COLOR), TIMEOUT)
            swatch.assertIsNotSelected()
            leave()
            compose.waitUntilDoesNotExist(hasText(DELETE_COLOR), TIMEOUT)
        }

        listOf(compose.onNodeWithTag(RED), custom()).forEach { builtIn ->
            builtIn.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
            builtIn.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
        }
        compose.onNodeWithTag(RED).performScrollTo().performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText(DELETE_COLOR).assertDoesNotExist()
    }

    @Test
    fun anUnusedCustomColorIsDeletedAfterTheQuestion() {
        saveColor("#2F4858")
        show()
        open(null)

        listOf<() -> Unit>(
            { compose.onNodeWithText("Cancel").performClick() },
            { back() },
            { compose.tapOutside() },
        ).forEach { leave ->
            chooseDeleteColor("#2F4858")
            compose.waitUntilAtLeastOneExists(hasText("Delete “Dark Blue”?"), TIMEOUT)
            leave()
            compose.waitUntilDoesNotExist(hasText("Delete “Dark Blue”?"), TIMEOUT)
            assertTrue("#2F4858" in colors())
        }

        chooseDeleteColor("#2F4858")
        compose.waitUntilAtLeastOneExists(hasText("Delete “Dark Blue”?"), TIMEOUT)
        compose.onNodeWithText(DELETE_COLOR).performClick()

        compose.waitUntilDoesNotExist(hasTestTag("#2F4858"), TIMEOUT)
        assertFalse("#2F4858" in colors())
        swatch("Red").assertIsSelected()
    }

    @Test
    fun aUsedCustomColorIsReplacedFromTheSheetAndItsTagsKeepTheMoveAfterDiscard() {
        saveColor("#6A5D2E")
        val id = tag("Moved by the color editor test", "#6A5D2E")
        val other = tag("Also moved by the color editor test", "#6A5D2E")
        val title = hasText("Delete “Yellow”?")
        show()
        open(id)

        listOf<() -> Unit>(
            { compose.onNodeWithText("Cancel").performClick() },
            { back() },
            { compose.tapOutside(heightFraction = 0.15f) },
            { compose.onNode(title).performTouchInput { swipeDown(endY = 2_000f) } },
        ).forEach { leave ->
            chooseDeleteColor("#6A5D2E")
            compose.waitUntilAtLeastOneExists(title, TIMEOUT)
            leave()
            compose.waitUntilDoesNotExist(title, TIMEOUT)
            assertTrue("#6A5D2E" in colors())
            assertEquals("#6A5D2E", storedById(id)?.color)
        }

        chooseDeleteColor("#6A5D2E")
        compose.waitUntilAtLeastOneExists(title, TIMEOUT)
        row("Blue").performScrollTo().performClick()

        compose.waitUntilDoesNotExist(hasTestTag("#6A5D2E"), TIMEOUT)
        swatch("Blue").assertIsSelected()
        assertEquals(BLUE, storedById(id)?.color)
        assertEquals(BLUE, storedById(other)?.color)
        close()
        compose.onNodeWithText(DISCARD).performClick()
        compose.waitUntilDoesNotExist(hasText(EDIT), TIMEOUT)
        assertEquals(BLUE, storedById(id)?.color)
        assertFalse("#6A5D2E" in colors())
    }

    @Test
    fun aFailedColorSaveLeavesTheDialogWithItsValues() {
        database.write { connection ->
            connection.prepare(
                "CREATE TRIGGER NoNewColor BEFORE INSERT ON UserColor BEGIN SELECT RAISE(ABORT, 'Full'); END",
            ).use { it.step() }
        }
        show()
        open(null)
        val before = colors()

        openCustom()
        typeHex("13315C")
        compose.onNodeWithText(OK).performClick()
        compose.waitUntilAtLeastOneExists(hasText(COULDNT_SAVE), TIMEOUT)
        compose.onNode(hasText(OK) and hasAnyAncestor(isDialog() and hasAnyDescendant(hasText(COULDNT_SAVE))))
            .performClick()

        compose.waitUntilDoesNotExist(hasText(COULDNT_SAVE), TIMEOUT)
        assertEquals("13315C", hexText())
        assertEquals(before, colors())
        swatch("Red").assertIsSelected()
    }

    @Test
    fun theColorDialogAndItsValuesSurviveRecreation() {
        show()
        open(null)
        openCustom()
        typeHex("4A6D3C")

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText(SHADE), TIMEOUT)
        assertEquals("4A6D3C", hexText())
    }

    @Test
    fun theReplacementSheetSurvivesRecreation() {
        saveColor("#54426B")
        val id = tag("Recreated by the color editor test", "#54426B")
        show()
        open(id)
        chooseDeleteColor("#54426B")
        compose.waitUntilAtLeastOneExists(hasText("Cancel"), TIMEOUT)

        compose.activityRule.scenario.recreate()
        show()

        compose.waitUntilAtLeastOneExists(hasText("Cancel"), TIMEOUT)
        row("Blue").assertExists()
        assertEquals("#54426B", storedById(id)?.color)
    }

    @LargestSizes
    @Test
    fun atTheLargestTextAndDisplaySizeTheDialogAndTheSheetCanBeReached() {
        saveColor("#8C4A2F")
        val id = tag("Large text in the color editor test", "#8C4A2F")
        show()
        open(id)

        openCustom()
        listOf("Hue", "Saturation", "Brightness").forEach {
            compose.assertOnScreen(compose.onNodeWithContentDescription(it).performScrollTo())
        }
        compose.assertOnScreen(hexField().performScrollTo())
        compose.assertOnScreen(compose.onNodeWithText(OK))
        compose.assertOnScreen(compose.onNodeWithText("Cancel"))
        compose.onNodeWithText("Cancel").performClick()
        compose.waitUntilDoesNotExist(hasText(SHADE), TIMEOUT)

        chooseDeleteColor("#8C4A2F")
        compose.waitUntilAtLeastOneExists(hasText("Cancel"), TIMEOUT)
        // The deleted color also reads Orange, so the palette's Orange says which of the two it is.
        NAMES.forEach {
            val name = hasText(it, substring = it == "Orange")
            compose.assertOnScreen(compose.onNode(name and hasClickAction()).performScrollTo())
        }
        compose.assertOnScreen(compose.onNodeWithText("Cancel").performScrollTo())
    }

    private fun custom() = swatch("Custom")

    private fun openCustom() {
        custom().performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText(SHADE), TIMEOUT)
    }

    // Told apart from the tag's name field by its label.
    private fun hexField() = compose.onNode(hasSetTextAction() and hasText("Hex"))

    private fun hexText(): String = hexField().fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun typeHex(text: String) {
        hexField().performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    private fun slider(name: String): Float = compose.onNodeWithContentDescription(name)
        .fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current

    /** The Hex field and both buttons stand over the keyboard, and a tap in the margin beside the card closes. */
    private fun assertStandsAboveTheKeyboard() {
        show()
        open(null)
        val before = colors()
        openCustom()

        hexField().performScrollTo().performClick()
        val view = (hexField().fetchSemanticsNode().root as ViewRootForTest).view
        compose.waitUntil(TIMEOUT) { imeHeight(view) > 0 }
        compose.waitUntil(TIMEOUT) {
            val keyboardTop = view.height - imeHeight(view)
            listOf(hexField(), compose.onNodeWithText(OK), compose.onNodeWithText("Cancel")).all {
                val node = it.fetchSemanticsNode()
                node.positionInRoot.y + node.size.height <= keyboardTop &&
                    node.boundsInRoot.height >= node.size.height - 1
            }
        }
        compose.tapOutside(heightFraction = 0.3f, widthFraction = 0.02f)

        compose.waitUntilDoesNotExist(hasText(SHADE), TIMEOUT)
        assertEquals(before, colors())
    }

    private fun showEditorAndColorDialog(fontScale: Float) {
        compose.setContent {
            WithFontScale(fontScale) {
                PracticingPrayerTheme { Editor(read("Church").copy(isColorDialogOpen = true, selectedHex = RED)) }
            }
        }
        compose.waitForIdle()
    }

    /** How far in from its field's start edge the label [label] starts: 4 dp above the field, 16 dp on it. */
    private fun labelInset(label: String): Dp {
        val box = compose.onNode(hasSetTextAction() and hasText(label)).fetchSemanticsNode()
        val words = compose.onNode(hasText(label) and hasAnyAncestor(hasSetTextAction()), useUnmergedTree = true)
            .fetchSemanticsNode()
        return with(box.layoutInfo.density) { (words.positionInRoot.x - box.positionInRoot.x).toDp() }
    }

    private fun chooseDeleteColor(hex: String) {
        compose.onNodeWithTag(hex).performScrollTo().performTouchInput { longClick() }
        compose.waitUntilAtLeastOneExists(hasText(DELETE_COLOR), TIMEOUT)
        compose.onNodeWithText(DELETE_COLOR).performClick()
    }

    /** A name in the replacement sheet, which a swatch speaks but does not show. */
    private fun row(name: String) = compose.onNode(hasText(name) and hasClickAction())

    private fun saveColor(hex: String) {
        UserColorStore(database).saveColor(hex, now)
    }

    private fun colors(): List<String> = UserColorStore(database).colors().map { it.hexValue }

    private fun show() {
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
    }

    private fun showContent(state: TagEditorState) = compose.setContent {
        PracticingPrayerTheme { Editor(state) }
    }

    @Composable
    private fun Editor(state: TagEditorState) = TagEditorContent(
        state = state,
        onNameChange = {},
        onSelectColor = {},
        onSave = {},
        onClose = {},
        onDelete = {},
        onConfirmDelete = {},
        onDismissDelete = {},
        onDismissError = {},
    )

    private fun read(name: String) = TagEditorState(isNew = false, name = name, openedName = name, isRead = true)

    private fun open(id: Long?, waitForField: Boolean = true) {
        compose.runOnIdle { navigator.open(EditorRoute.TagEditor(id)) }
        compose.waitForIdle()
        if (waitForField) compose.waitUntilAtLeastOneExists(hasSetTextAction() or hasText(SYSTEM), TIMEOUT)
    }

    /** Sets the text with no focus, so that no keyboard takes the next Back. */
    private fun type(text: String) {
        compose.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    // By the editable text, because a disabled field offers no action to type into it.
    private fun fieldText(): String = compose
        .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
        .fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun swatch(name: String) = compose.onNode(hasContentDescription(name))

    private fun askToDelete() {
        compose.onNodeWithText(DELETE).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasText(REMOVED), TIMEOUT)
    }

    // The editor is a dialog too, so the question is told apart by its message.
    private fun confirmDelete() {
        compose.onNode(hasText(DELETE) and hasAnyAncestor(isDialog() and hasAnyDescendant(hasText(REMOVED))))
            .performClick()
    }

    private fun close() = compose.onNodeWithContentDescription("Close").performClick()

    private fun back() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(300, TIMEOUT)
        compose.pressSystemBack()
    }

    private fun tag(name: String, color: String): Long = TagStore(database).createTag(name, color, now).id

    private fun stored(name: String): PrayerTagRecord? =
        TagStore(database).tags().map { it.tag }.firstOrNull { it.name == name }

    private fun storedById(id: Long): PrayerTagRecord? = database.read { PrayerTagRecord.fetch(it, id) }

    private fun links(tagId: Long): Int = database.read { connection ->
        connection.prepare("SELECT COUNT(*) FROM PrayerCardTag WHERE PrayerTagId = ?").use {
            it.bindLong(1, tagId)
            it.step()
            it.getInt(0)
        }
    }

    private companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()

        const val HOME = "Tag editor test home"
        const val NEW = "New Tag"
        const val EDIT = "Edit Tag"
        const val SAVE = "Save"
        const val SAVED = "Tag saved"
        const val OK = "OK"
        const val DELETE = "Delete Tag"
        const val NOTE = "This is a system-managed tag. You can change its color, but not its name."
        const val REMOVED = "It will be removed from all prayers."
        const val DISCARD = "Discard Changes"
        const val SYSTEM = TagStore.recentlyNotifiedName
        const val SHADE = "Shade"
        const val DELETE_COLOR = "Delete Color"
        const val COULDNT_SAVE = "Couldn't Save"
        const val TIMEOUT = 10_000L
        val NAMES = listOf("Red", "Orange", "Brown", "Teal", "Blue", "Purple", "Pink", "Gray")
        val RED = UserColorStore.defaultPaletteHexValues[0]
        val BLUE = UserColorStore.defaultPaletteHexValues[4]
    }
}
