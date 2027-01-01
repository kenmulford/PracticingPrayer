package com.multithreadedllc.prayercards.tags

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.accessibility.disableAccessibilityChecks
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.assertOnScreen
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.tags.UserColorStore
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

private const val SETTLE_MILLIS = 300L

private val RED = UserColorStore.defaultPaletteHexValues[0]

private val ORANGE = UserColorStore.defaultPaletteHexValues[1]

private val BLUE = UserColorStore.defaultPaletteHexValues[4]

/**
 * What TalkBack reads and does on Tags, the tag editor, the tag picker and the tag filter, with the
 * accessibility checks on. Each test starts on Home over a database of its own, whose tags carry the
 * test's name. The checks start on the screen under test, so that no screen on the way there fails it.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TagsAccessibilityTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private lateinit var services: AppServices

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("TagsAccessibilityTests-${testName.methodName}")

    private val database: PrayerDatabase
        get() = checkNotNull(services.database)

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
            isOnboardingSuppressed = true,
        )
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
    }

    @After
    fun closeDatabase() {
        scope.cancel()
        services.database?.close()
        directory.deleteRecursively()
    }

    @Test
    fun aTagRowIsReadWithItsCountAndOffersEditAndDelete() {
        val name = named("Family")
        val tag = addTag(name)
        PrayerStore(database).create(PrayerDraft(addCard(), named("Prayer"), tagIds = listOf(tag)), LocalDateTime.now())
        openTags()
        await(row(name))
        checkWindow(row(name))

        rowNode(name)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(prayers(1))))
            .assertHasClickAction()
        assertEquals(listOf(string(R.string.edit_tag), string(R.string.delete_tag)), actions(name))

        rowNode(name).performCustomAccessibilityActionWithLabel(string(R.string.delete_tag))
        val question = string(R.string.delete_named, name)
        await(hasText(question))
        checkWindow(hasText(question))
        compose.onNodeWithText(string(R.string.removed_from_all_prayers)).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.delete_tag)).assertIsEnabled()
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.waitUntilDoesNotExist(hasText(question), TIMEOUT_MILLIS)
        assertEquals(1, TagStore(database).tags().count { it.tag.name == name })

        openEditor(name)
        compose.onNodeWithText(string(R.string.edit_tag)).assertIsDisplayed()
    }

    @Test
    fun theSystemTagSaysSystemAndOffersNoActions() {
        val system = TagStore.recentlyNotifiedName
        openTags()
        await(row(system))
        checkWindow(row(system))

        rowNode(system)
            .assert(hasText(string(R.string.system)))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(prayers(0))))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
            .assertHasClickAction()
        assertEquals(emptyList<String>(), actions(system))
    }

    @Test
    fun swatchesAreReadByColorAndStateAndOnlyACustomOneCanBeDeleted() {
        val custom = "#8C4A2F"
        UserColorStore(database).saveColor(custom, LocalDateTime.now())
        val name = named("Swatches")
        addTag(name, BLUE)
        openTags()
        openEditor(name)
        // A change first, because Save is off until there is one.
        type(named("Renamed"))
        checkWindow(nameField())

        compose.onNode(nameField()).assert(hasText(named("Renamed")))
        compose.onNodeWithText(string(R.string.color))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        swatch(BLUE)
            .assert(hasContentDescription(string(R.string.blue)))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsSelected()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        swatch(RED)
            .assert(hasContentDescription(string(R.string.red)))
            .assertIsNotSelected()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
        val orange = string(R.string.orange)
        swatch(ORANGE)
            .assert(hasContentDescription(string(R.string.name_position_of_total, orange, 1, 2)))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions))
        val second = string(R.string.name_position_of_total, orange, 2, 2)
        swatch(custom).assert(hasContentDescription(second)).assertIsNotSelected()

        swatch(custom).performScrollTo().performCustomAccessibilityActionWithLabel(string(R.string.delete_color))

        val question = string(R.string.delete_named, second)
        await(hasText(question))
        checkWindow(hasText(question))
        compose.onNodeWithText(string(R.string.delete_color)).assertIsEnabled()
        compose.onNodeWithText(string(R.string.cancel)).performClick()
        compose.waitUntilDoesNotExist(hasText(question), TIMEOUT_MILLIS)
        assertEquals(1, UserColorStore(database).colors().count { it.hexValue.equals(custom, ignoreCase = true) })
    }

    @Test
    fun theCustomControlIsAButtonSelectedOnlyForAColorNoSwatchHas() {
        val swatched = named("Swatched")
        val outside = named("Outside")
        addTag(swatched, BLUE)
        addTag(outside, "#123456")
        openTags()
        openEditor(swatched)
        checkWindow(nameField())

        custom()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assertIsNotSelected()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        compose.disableAccessibilityChecks()
        compose.onNodeWithContentDescription(string(R.string.close)).performClick()
        compose.waitUntilDoesNotExist(nameField(), TIMEOUT_MILLIS)

        openEditor(outside)
        type(named("Renamed"))
        checkWindow(nameField())

        custom().assertIsSelected()
        swatch(BLUE).assertIsNotSelected()
    }

    @Test
    fun theSlidersAreReadByNameAndValueAndAnAdjustChangesTheColor() {
        val name = named("Sliders")
        addTag(name, RED)
        openTags()
        openEditor(name)
        openColorDialog()
        checkWindow(hasText(string(R.string.shade)))

        compose.onNodeWithText(string(R.string.shade))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading))
        preview().assert(hasContentDescription(string(R.string.red), substring = true))
        listOf(R.string.hue to 225f, R.string.saturation to 0.9f, R.string.brightness to 0.5f).forEach { (label, target) ->
            val slider = compose.onNodeWithContentDescription(string(label))
            slider.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            val before = hexText()

            slider.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(target) }
            compose.waitForIdle()

            val current = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
            assertEquals(target, current, 0.01f)
            assertNotEquals(before, hexText())
        }
        preview().assert(hasContentDescription(string(R.string.blue), substring = true))
        compose.onNodeWithText(string(R.string.ok)).assertIsEnabled()
    }

    @Test
    fun theFilterButtonStatesTheChosenTagsAndItsRowsAreCheckBoxes() {
        val family = named("Family")
        val grief = named("Grief")
        addTag(family)
        addTag(grief)
        choosePrayersFromHome()
        awaitFilter()
        checkWindow(filterButtonMatcher())

        filterButton().assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        openFilter()
        checkWindow(sheetTitle())
        listOf(family, grief).forEach {
            choice(it)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
                .assertIsOff()
                .performClick()
            choice(it).assertIsOn()
        }
        closeFilter()

        filterButton()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "$family, $grief"))
        checkWindow(filterButtonMatcher())
    }

    @Test
    fun thePickerRowsAreCheckBoxesAndTheCreateRowIsReadOnce() {
        val family = named("Family")
        val grief = named("Grief")
        addTag(family)
        addCard()
        choosePrayersFromHome()
        openPicker()
        await(hasText(family) and isToggleable())
        checkWindow(searchField())

        choice(family)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
            .assertIsOff()
            .performClick()
        choice(family).assertIsOn()

        search(grief)

        createRow(grief)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Text))
        compose.onNodeWithText(string(R.string.create_quoted_name, grief), useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @LargestSizes
    @Test
    fun editorAndColorDialogAtTheLargestSizes() {
        val name = named("Neighbors")
        addTag(name, BLUE)
        openTags()
        openEditor(name)
        assertEquals(2f, compose.activity.resources.configuration.fontScale)
        type(named("Renamed"))
        checkWindow(nameField())

        compose.assertOnScreen(compose.onNodeWithContentDescription(string(R.string.close)))
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.save)))
        UserColorStore.defaultPaletteHexValues.forEach {
            compose.assertOnScreen(swatch(it).performScrollTo())
        }
        compose.assertOnScreen(custom().performScrollTo())
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.delete_tag)).performScrollTo())

        openColorDialog()
        checkWindow(hasText(string(R.string.shade)))
        listOf(R.string.hue, R.string.saturation, R.string.brightness).forEach {
            compose.assertOnScreen(compose.onNodeWithContentDescription(string(it)).performScrollTo())
        }
        compose.assertOnScreen(compose.onNode(hexField()).performScrollTo())
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.ok)))
        compose.assertOnScreen(compose.onNodeWithText(string(R.string.cancel)))
    }

    @LargestSizes
    @Test
    fun filterAndPickerAtTheLargestSizes() {
        val family = named("Family")
        val grief = named("Grief")
        addTag(family)
        addCard()
        choosePrayersFromHome()
        awaitFilter()
        assertEquals(2f, compose.activity.resources.configuration.fontScale)

        openFilter()
        checkWindow(sheetTitle())
        compose.assertOnScreen(compose.onNode(sheetTitle()))
        compose.assertOnScreen(choice(family).performScrollTo())
        compose.disableAccessibilityChecks()
        closeFilter()

        openPicker()
        await(hasText(family) and isToggleable())
        checkWindow(searchField())
        compose.assertOnScreen(compose.onNodeWithContentDescription(string(R.string.navigate_up)))
        compose.assertOnScreen(choice(family).performScrollTo())
        search(grief)
        compose.assertOnScreen(createRow(grief).performScrollTo())
    }

    private fun named(name: String) = "$name ${testName.methodName}"

    private fun string(id: Int, vararg arguments: Any) = compose.activity.getString(id, *arguments)

    private fun prayers(count: Int) =
        compose.activity.resources.getQuantityString(R.plurals.prayer_count, count, count)

    private fun addTag(name: String, color: String = BLUE): Long =
        TagStore(database).createTag(name, color, LocalDateTime.now()).id

    private fun addCard(): Long =
        CardMutations(database, preferences).create(CardDraft(named("Card")), LocalDateTime.now()).id

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    /** Checks the window that holds [matcher] now, and again before each action that follows. */
    private fun checkWindow(matcher: SemanticsMatcher) {
        compose.enableAccessibilityChecks()
        val window = compose.onAllNodes(isRoot() and hasAnyDescendant(matcher))
        // A check of no window would pass.
        window.assertCountEquals(1)
        window.tryPerformAccessibilityChecks()
    }

    private fun startOnHome() {
        val snackbar = AppSnackbar()
        compose.setContent {
            WithoutKeyboard {
                PracticingPrayerTheme {
                    CompositionLocalProvider(LocalAppSnackbar provides snackbar) { AppShell(services) }
                }
            }
        }
        compose.onNode(destination(R.string.home)).assertIsSelected()
    }

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun choose(label: Int) {
        compose.onNode(destination(label)).performClick()
        compose.waitForIdle()
    }

    private fun openTags() {
        startOnHome()
        choose(R.string.tags)
    }

    private fun choosePrayersFromHome() {
        startOnHome()
        choose(R.string.prayers)
    }

    private fun row(name: String) = hasText(name) and hasClickAction()

    private fun rowNode(name: String) = compose.onNode(row(name))

    private fun actions(name: String) =
        rowNode(name).fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }

    private fun nameField() = hasSetTextAction() and hasText(string(R.string.name))

    // Told apart from the tag's name field by its label.
    private fun hexField() = hasSetTextAction() and hasText(string(R.string.hex))

    private fun hexText(): String =
        compose.onNode(hexField()).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun openEditor(name: String) {
        await(row(name))
        rowNode(name).performCustomAccessibilityActionWithLabel(string(R.string.edit_tag))
        await(nameField() and hasText(name))
    }

    /** With no focus, as the keyboard is not what these tests are about. */
    private fun type(text: String) {
        compose.onNode(nameField()).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    private fun swatch(hex: String) = compose.onNodeWithTag(hex)

    private fun custom() = compose.onNodeWithContentDescription(string(R.string.custom))

    private fun openColorDialog() {
        custom().performScrollTo().performClick()
        await(hasText(string(R.string.shade)))
    }

    /** The color dialog's box of the chosen color. */
    private fun preview() = compose.onNode(
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite) and
            hasAnyAncestor(isDialog() and hasAnyDescendant(hasText(string(R.string.shade)))),
    )

    private fun filterButtonMatcher() = hasContentDescription(string(R.string.filter))

    private fun filterButton() = compose.onNode(filterButtonMatcher())

    private fun awaitFilter() = await(filterButtonMatcher() and isEnabled())

    private fun sheetTitle() =
        hasText(string(R.string.filter)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun openFilter() {
        filterButton().performClick()
        await(sheetTitle())
        compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }
    }

    private fun closeFilter() {
        // A window that just opened takes keys only once it has the focus.
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
        compose.pressSystemBack()
        compose.waitUntilDoesNotExist(sheetTitle(), TIMEOUT_MILLIS)
    }

    private fun choice(name: String) = compose.onNode(hasText(name) and isToggleable())

    /** From the Prayers tab, through the Tags row of a new prayer. */
    private fun openPicker() {
        val newPrayer = hasContentDescription(string(R.string.new_prayer)) and hasClickAction()
        await(newPrayer)
        compose.onNode(newPrayer).performClick()
        val tagsRow = hasText(string(R.string.tags)) and hasClickAction() and hasAnyAncestor(isDialog())
        await(tagsRow)
        compose.onNode(tagsRow).performScrollTo().performClick()
        await(searchField())
    }

    private fun searchField() = hasSetTextAction() and hasText(string(R.string.search_or_create_tags))

    private fun search(text: String) {
        compose.onNode(searchField()).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        await(hasContentDescription(string(R.string.create_name, text)))
    }

    private fun createRow(name: String) = compose.onNodeWithContentDescription(string(R.string.create_name, name))
}
