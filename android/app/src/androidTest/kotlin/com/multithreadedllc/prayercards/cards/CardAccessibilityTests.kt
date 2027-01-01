package com.multithreadedllc.prayercards.cards

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DarkMode
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasContentDescriptionExactly
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.assertUncut
import com.multithreadedllc.prayercards.AppSnackbar
import com.multithreadedllc.prayercards.DeviceSettingsRule
import com.multithreadedllc.prayercards.EditorHost
import com.multithreadedllc.prayercards.LargestSizes
import com.multithreadedllc.prayercards.LocalAppSnackbar
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.collections.CollectionEditorContent
import com.multithreadedllc.prayercards.collections.CollectionEditorState
import com.multithreadedllc.prayercards.imeHeight
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.data.CardBoxRecord
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayers.samplePrayer
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L
private const val SETTLE_MILLIS = 500L
private const val EDITOR = "card-accessibility-editor"
private const val NAME = "Card accessibility Mitchell"
private const val COLLECTION = "Card accessibility church"
private const val LONG_NAME = "Card accessibility Mitchell family as they settle into a new town"
private const val LONG_COLLECTION = "Card accessibility neighbors and friends who asked us to keep praying"

/** The narrowest window, which the largest display size gives a phone. */
private val LARGEST_DISPLAY = DpSize(320.dp, 640.dp)

/**
 * What TalkBack reads on the card page, the card and collection editors and Move To, and how they lay out at
 * the largest text. Each test shows one screen from data of its own, with no database behind it.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class CardAccessibilityTests {
    private val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(DeviceSettingsRule()).around(compose)

    private var isDark by mutableStateOf(false)

    @Test
    fun theHeaderIsOneHeadingThatReadsEachMarkAndTheLastPraying() {
        var shown by mutableStateOf(detail(isFavorite = true, isHidden = true))
        show { CardPage(shown) }
        val hidden = string(R.string.hidden)
        val favorite = string(R.string.favorite)
        val prayed = compose.activity.getString(R.string.last_prayed_date, "December 3")

        compose.onAllNodes(isHeading()).assertCountEquals(1)
        compose.onNode(isHeading())
            .assert(hasContentDescriptionExactly("$NAME, $hidden, $favorite, $COLLECTION, $prayed"))

        compose.runOnIdle { shown = detail(lastPrayed = null) }

        compose.onNode(isHeading())
            .assert(hasContentDescriptionExactly("$NAME, $COLLECTION, ${string(R.string.not_prayed_yet)}"))
    }

    @Test
    fun theAnsweredButtonSaysWhetherItIsExpandedAfterEachTap() {
        val first = samplePrayer(2, "Card accessibility knee surgery", NAME, LocalDate.of(2026, 12, 3))
        val second = samplePrayer(3, "Card accessibility new job", NAME, LocalDate.of(2026, 11, 28))
        val active = samplePrayer(1, "Card accessibility peace", NAME)
        var state by mutableStateOf(loaded(detail(prayers = listOf(active, first, second))))
        show {
            CardDetailContent(
                state,
                "",
                CardDetailActions(
                    onToggleAnswered = { state = state.copy(isAnsweredExpanded = !state.isAnsweredExpanded) },
                ),
            )
        }
        val button = compose.onNode(answered(2) and isRole(Role.Button))

        // The action TalkBack runs, which the pinned "Pray" button cannot take the way it can a tap.
        button.assert(hasState(R.string.collapsed)).performSemanticsAction(SemanticsActions.OnClick)
        button.assert(hasState(R.string.expanded)).performSemanticsAction(SemanticsActions.OnClick)
        button.assert(hasState(R.string.collapsed))

        compose.runOnIdle { state = loaded(detail(prayers = listOf(active, first))) }
        compose.onNode(answered(1) and isRole(Role.Button)).assertExists()

        compose.runOnIdle { state = loaded(detail(prayers = listOf(active))) }
        compose.onNode(hasText("Answered", substring = true) and hasClickAction()).assertDoesNotExist()
    }

    @Test
    fun aCardWithNoPrayersIsReachedByScrollingAtTheLargestText() {
        show(fontScale = 2f) { CardPage(detail()) }

        compose.onNode(isHeading()).assertIsDisplayed()
        listOf(R.string.no_prayers, R.string.add_a_prayer_to_this_card).forEach {
            compose.onNodeWithText(string(it)).performScrollTo().assertIsDisplayed()
        }
        compose.onNode(hasText(string(R.string.new_prayer)) and hasClickAction()).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theHeaderWrapsInFullAtTheLargestTextInLightAndDark() {
        show(fontScale = 2f) {
            CardPage(detail(title = LONG_NAME, collectionName = LONG_COLLECTION, isFavorite = true, isHidden = true))
        }
        val prayed = compose.activity.getString(R.string.last_prayed_date, "December 3")

        listOf(false, true).forEach { dark ->
            compose.runOnIdle { isDark = dark }

            assertWrapsInFull(words(LONG_NAME))
            assertWrapsInFull(words(LONG_COLLECTION))
            assertTrue(bounds(words(LONG_NAME)).bottom <= bounds(words(LONG_COLLECTION)).top + 1f)
            assertTrue(bounds(words(LONG_COLLECTION)).bottom <= bounds(words(prayed)).top + 1f)

            val page = compose.onNodeWithTag("card-page").fetchSemanticsNode()
            listOf("hidden-mark", "favorite-star").forEach { tag ->
                val mark = compose.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
                assertEquals(tag, mark.size.width.toFloat(), mark.boundsInRoot.width, 1f)
                assertTrue(tag, mark.boundsInRoot.right <= page.boundsInRoot.right)
            }
            // The page's 16 dp margin, then 10 dp inside the card.
            val edge = with(page.layoutInfo.density) { 26.dp.toPx() }
            assertEquals(edge, bounds(words(LONG_COLLECTION)).left - page.boundsInRoot.left, 2f)
        }
    }

    @Test
    fun theLastLineScrollsClearOfThePrayButtonAtTheLargestText() {
        val prayers = (1L..4L).map { samplePrayer(it, "Card accessibility prayer number $it", NAME) } +
            samplePrayer(5, "Card accessibility answered", NAME, LocalDate.of(2026, 12, 3))
        show(fontScale = 2f) { CardPage(detail(prayers = prayers)) }

        compose.onNodeWithTag("card-page").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitForIdle()

        val line = compose.onNode(answered(1) and hasClickAction()).assertIsDisplayed()
        val pray = compose.onNode(hasText(string(R.string.pray)) and hasClickAction())
        pray.assertIsDisplayed().assertHeightIsAtLeast(56.dp)
        assertTrue(bounds(line).bottom <= bounds(pray).top)
        assertUncut(string(R.string.pray), layout(words(string(R.string.pray))))
    }

    @Test
    fun theCardEditorsFieldsReadTheirLabelsEmptyAndFilled() {
        val title = TextFieldState()
        var state by mutableStateOf(editor(phase = CardEditorPhase.Unreadable))
        show { CardEditor(state, title) }
        val label = string(R.string.collection)
        val field = compose.onNodeWithTag("collection-field")

        compose.onNode(titleField()).assertExists()
        field.assertTextContains(label)
        assertEquals("", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)

        compose.runOnIdle {
            title.setTextAndPlaceCursorAtEnd(NAME)
            state = editor(boxId = 1)
        }

        compose.onNode(titleField()).assertTextContains(NAME)
        field.assertTextContains(label).assertTextContains(COLLECTION)

        compose.runOnIdle { state = editor(boxId = 2) }

        val locked = compose.activity.getString(R.string.name_locked, LONG_COLLECTION)
        field.assert(
            hasContentDescription(compose.activity.getString(R.string.label_and_value, label, locked)),
        )
    }

    @Test
    fun theCollectionEditorsFieldAndSwitchReadTheirLabels() {
        val name = TextFieldState()
        var state by mutableStateOf(CollectionEditorState(isNew = true, openedName = "", isRead = true))
        show { CollectionEditor(state, name) }
        val field = compose.onNode(hasSetTextAction())

        field.assertTextContains(string(R.string.name))
        compose.runOnIdle { name.setTextAndPlaceCursorAtEnd(COLLECTION) }
        field.assertTextContains(string(R.string.name)).assertTextContains(COLLECTION)

        compose.onAllNodes(isToggleable()).assertCountEquals(1)
        val switch = compose.onNode(isToggleable())
        switch.assert(hasText(string(R.string.protect_all_cards)) and isRole(Role.Switch)).assertIsOff()
        compose.runOnIdle { state = state.copy(protectAllCards = true) }
        switch.assertIsOn()
    }

    @Test
    fun theCardEditorsProtectionNoteIsReadRightAfterTheChoices() {
        show { CardEditor(editor(protection = CardProtectionMode.LockedVisible), TextFieldState()) }

        segment(R.string.off).assertIsNotSelected()
        segment(R.string.locked).assertIsSelected()
        segment(R.string.hidden).assertIsNotSelected()
        compose.onNodeWithText(string(R.string.locked_card_note))
            .assert(hasParent(groupOf(hasText(string(R.string.off)))))
    }

    @Test
    fun theCollectionEditorsProtectionNoteIsReadRightAfterTheChoices() {
        show { CollectionEditor(protectedCollection(), TextFieldState(COLLECTION)) }

        segment(R.string.locked).assertIsSelected()
        segment(R.string.hidden).assertIsNotSelected()
        compose.onNodeWithText(string(R.string.inherited_protection_note))
            .assert(hasParent(groupOf(hasText(string(R.string.hidden)))))
    }

    @Test
    fun atTheLargestTextTheCardEditorsMenuReadsItsChoiceAndTheNoteFollows() {
        show(fontScale = 2f) { CardEditor(editor(), TextFieldState()) }

        assertProtectionMenu(
            current = R.string.off,
            others = listOf(R.string.locked, R.string.hidden),
            note = R.string.anyone_can_see_card,
        )
    }

    @Test
    fun atTheLargestTextTheCollectionEditorsMenuReadsItsChoiceAndTheNoteFollows() {
        show(fontScale = 2f) { CollectionEditor(protectedCollection(), TextFieldState(COLLECTION)) }

        assertProtectionMenu(
            current = R.string.locked,
            others = listOf(R.string.hidden),
            note = R.string.inherited_protection_note,
        )
    }

    @Test
    fun theCardEditorsButtonsReadAsDisabledWhileTheyAreOff() {
        var state by mutableStateOf(editor(isNew = true))
        val title = TextFieldState()
        show { CardEditor(state, title) }

        compose.onNodeWithText(string(R.string.save)).assertIsNotEnabled()
        compose.onNodeWithText(string(R.string.save_and_add_another)).assertIsNotEnabled()

        compose.runOnIdle { state = editor(isBusy = true) }

        listOf(R.string.save, R.string.archive_card, R.string.delete_card).forEach {
            compose.onNodeWithText(string(it)).assertIsNotEnabled()
        }

        compose.runOnIdle { state = editor(isBusy = true, isArchived = true) }

        compose.onNodeWithText(string(R.string.unarchive_card)).assertIsNotEnabled()
    }

    @Test
    fun theCollectionEditorsButtonsReadAsDisabledWhileTheyAreOff() {
        val state = CollectionEditorState(isNew = false, name = COLLECTION, openedName = COLLECTION, isRead = true)
        show { CollectionEditor(state, TextFieldState(COLLECTION), isDeleting = true) }

        compose.onNodeWithText(string(R.string.save)).assertIsNotEnabled()
        compose.onNodeWithText(string(R.string.delete_collection)).assertIsNotEnabled()
    }

    @Test
    fun atTheLargestTextTheCardEditorPutsEachLabelAboveItsFieldAndWrapsInFull() {
        show(fontScale = 2f) {
            CardEditor(editor(boxId = 2, protection = CardProtectionMode.LockedVisible), TextFieldState(LONG_NAME))
        }
        val collectionField = hasTestTag("collection-field")

        listOf(false, true).forEach { dark ->
            compose.runOnIdle { isDark = dark }

            assertLabelAbove(titleField(), hasSetTextAction(), string(R.string.title))
            assertLabelAbove(collectionField, collectionField, string(R.string.collection))
            assertWrapsInFull(compose.onNode(titleField()))
            assertWrapsInFull(compose.onNode(collectionField))
            assertWrapsInFull(words(string(R.string.locked_card_note)))
        }
        compose.onNodeWithText(string(R.string.archive_card)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(string(R.string.delete_card)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun atTheLargestTextTheCollectionEditorPutsTheLabelAboveItsFieldAndWrapsInFull() {
        show(fontScale = 2f) { CollectionEditor(protectedCollection(), TextFieldState(LONG_COLLECTION)) }

        listOf(false, true).forEach { dark ->
            compose.runOnIdle { isDark = dark }

            assertLabelAbove(hasSetTextAction(), hasSetTextAction(), string(R.string.name))
            assertWrapsInFull(compose.onNode(hasSetTextAction()))
            assertWrapsInFull(words(string(R.string.inherited_protection_note)))
        }
        compose.onNodeWithText(string(R.string.delete_collection)).performScrollTo().assertIsDisplayed()
    }

    @LargestSizes
    @Test
    fun theFocusedTitleStaysAboveTheKeyboardAtTheLargestSizes() {
        showInWindow { CardEditor(editor(), TextFieldState(LONG_NAME), Modifier.testTag(EDITOR)) }

        assertStaysAboveTheKeyboard(titleField())
    }

    @LargestSizes
    @Test
    fun theFocusedNameStaysAboveTheKeyboardAtTheLargestSizes() {
        showInWindow {
            CollectionEditor(protectedCollection(), TextFieldState(LONG_COLLECTION), Modifier.testTag(EDITOR))
        }

        assertStaysAboveTheKeyboard(hasSetTextAction())
    }

    @Test
    fun moveToReadsTheCurrentCollectionAsSelectedAndALockedOneInWords() {
        val choices = listOf(choice(1, COLLECTION), choice(2, LONG_COLLECTION, isLocked = true))
        show { MoveToCollectionSheet(choices, currentCollectionId = 2, onSelect = {}, onDismiss = {}) }
        val locked = compose.activity.getString(R.string.name_locked, LONG_COLLECTION)

        compose.onNode(hasContentDescription(locked) and isSelectable()).assertIsSelected()
        compose.onNode(hasText(COLLECTION) and isSelectable()).assertIsNotSelected()
        compose.onNode(hasText(string(R.string.loose_cards)) and isSelectable()).assertIsNotSelected()
    }

    @LargestSizes
    @Test
    fun moveToWrapsEachNameAndScrollsToEveryRowAtTheLargestSizes() {
        // Long enough to wrap in the widest sheet too.
        val names = (1..8).map { "$COLLECTION $it, for everyone we have promised to pray for since the retreat in May" }
        val choices = names.mapIndexed { index, name -> choice(index + 1L, name) }
        compose.setContent {
            PracticingPrayerTheme {
                MoveToCollectionSheet(choices, currentCollectionId = 1, onSelect = {}, onDismiss = {})
            }
        }

        names.forEach { name ->
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(name))
            compose.onNode(hasText(name) and isSelectable()).assertIsDisplayed()
            assertWrapsInFull(words(name))
        }
    }

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) = compose.setContent {
        DeviceConfigurationOverride(
            DeviceConfigurationOverride.ForcedSize(LARGEST_DISPLAY) then
                DeviceConfigurationOverride.FontScale(fontScale) then
                DeviceConfigurationOverride.DarkMode(isDark),
        ) {
            val snackbar = remember { AppSnackbar() }
            WithoutKeyboard {
                PracticingPrayerTheme {
                    CompositionLocalProvider(LocalAppSnackbar provides snackbar, content = content)
                }
            }
        }
    }

    /** In a window of its own as the app shows an editor, which the keyboard and the device's sizes reach. */
    private fun showInWindow(content: @Composable () -> Unit) =
        compose.setContent { EditorHost(open = true, dark = false, onDismiss = {}, content = content) }

    @Composable
    private fun CardPage(detail: CardDetail) = CardDetailContent(loaded(detail), "", CardDetailActions())

    @Composable
    private fun CardEditor(state: CardEditorState, title: TextFieldState, modifier: Modifier = Modifier) =
        CardEditorContent(
            state = state,
            title = title,
            onCollectionChange = {},
            onProtectionChange = {},
            onSave = {},
            onSaveAndAddAnother = {},
            onArchive = {},
            onUnarchive = {},
            onDelete = {},
            onDismissFailure = {},
            onClose = {},
            modifier = modifier,
        )

    @Composable
    private fun CollectionEditor(
        state: CollectionEditorState,
        name: TextFieldState,
        modifier: Modifier = Modifier,
        isDeleting: Boolean = false,
    ) = CollectionEditorContent(
        state = state,
        onNameChange = {},
        onProtectAllChange = {},
        onProtectionModeChange = {},
        onSave = {},
        onClose = {},
        onDelete = {},
        onDismissError = {},
        modifier = modifier,
        isDeleting = isDeleting,
        name = name,
    )

    private fun loaded(detail: CardDetail) = CardDetailState(CardContent.Loaded(detail))

    private fun detail(
        title: String = NAME,
        collectionName: String = COLLECTION,
        lastPrayed: LocalDateTime? = LocalDateTime.of(LocalDate.now().year, 12, 3, 9, 30),
        isFavorite: Boolean = false,
        isHidden: Boolean = false,
        prayers: List<PrayerListItem> = emptyList(),
    ) = CardDetail(
        card = PrayerCardRecord(
            id = 1,
            title = title,
            canNotify = false,
            prayerFrequency = PrayerFrequency.Weekly,
            isAnswered = false,
            isFavorite = isFavorite,
            isSystem = false,
            isImported = false,
            protectionMode = CardProtectionMode.Unprotected,
            boxId = 1,
            preArchiveBoxId = null,
            systemKey = null,
            createdAtTicks = 0,
            updatedAtTicks = 0,
        ),
        collectionName = collectionName,
        isArchived = false,
        lastPrayed = lastPrayed,
        prayers = prayers,
        isHidden = isHidden,
    )

    private fun choice(id: Long, name: String, isLocked: Boolean = false) = ListedCollection(
        CardBoxRecord(
            id = id,
            name = name,
            isSystem = false,
            systemKey = null,
            sortOrder = 0,
            protectAllCards = isLocked,
            cardProtectionMode = if (isLocked) CardProtectionMode.LockedVisible else CardProtectionMode.Unprotected,
            createdAtTicks = 0,
            updatedAtTicks = 0,
        ),
        isLocked = isLocked,
    )

    private fun editor(
        isNew: Boolean = false,
        phase: CardEditorPhase = CardEditorPhase.Ready,
        boxId: Long = 0,
        protection: CardProtectionMode = CardProtectionMode.Unprotected,
        isBusy: Boolean = false,
        isArchived: Boolean = false,
    ) = CardEditorState(
        isNew = isNew,
        phase = phase,
        isRead = true,
        boxId = boxId,
        openedBoxId = boxId,
        protection = protection,
        openedProtection = protection,
        collections = listOf(choice(1, COLLECTION), choice(2, LONG_COLLECTION, isLocked = true)),
        prayerCount = 0,
        isBusy = isBusy,
        isArchived = isArchived,
    )

    private fun protectedCollection() = CollectionEditorState(
        isNew = false,
        name = COLLECTION,
        openedName = COLLECTION,
        protectAllCards = true,
        openedProtectAllCards = true,
        storedMode = CardProtectionMode.LockedVisible,
        isRead = true,
    )

    private fun string(id: Int) = compose.activity.getString(id)

    private fun isRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)

    private fun hasState(id: Int) =
        SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, string(id))

    private fun answered(count: Int) = hasText(compose.activity.getString(R.string.answered_count, count))

    private fun titleField() = hasSetTextAction() and hasText(string(R.string.title))

    private fun segment(choice: Int) = compose.onNode(hasText(string(choice)) and isRole(Role.RadioButton))

    /** A group that TalkBack reads through before it goes on, which holds [control] and no text field. */
    private fun groupOf(control: SemanticsMatcher) =
        SemanticsMatcher.expectValue(SemanticsProperties.IsTraversalGroup, true) and
            hasAnyDescendant(control) and
            !hasAnyDescendant(hasSetTextAction())

    private fun assertProtectionMenu(current: Int, others: List<Int>, note: Int) {
        val button = hasText(string(current)) and isRole(Role.DropdownList)
        compose.onNodeWithText(string(note)).assert(hasParent(groupOf(button)))

        compose.onNode(button).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(hasClickAction() and hasAnyAncestor(isPopup()), TIMEOUT_MILLIS)

        item(current).assertIsSelected()
        others.forEach { item(it).assertIsNotSelected() }
    }

    private fun item(label: Int) =
        compose.onNode(hasText(string(label)) and hasClickAction() and hasAnyAncestor(isPopup()))

    private fun words(text: String) = compose.onNodeWithText(text, useUnmergedTree = true)

    /** Not clipped, so that a node scrolled out of view still tells where it is. */
    private fun bounds(node: SemanticsNodeInteraction) =
        node.fetchSemanticsNode().let { Rect(it.positionInRoot, it.size.toSize()) }

    private fun layout(node: SemanticsNodeInteraction): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }

    private fun assertWrapsInFull(node: SemanticsNodeInteraction) {
        val layout = layout(node)
        val text = layout.layoutInput.text.text
        assertTrue("$text is on one line", layout.lineCount > 1)
        assertUncut(text, layout)
    }

    /** [owner] finds the field among a label's ancestors, where the field has no text of its own. */
    private fun assertLabelAbove(field: SemanticsMatcher, owner: SemanticsMatcher, label: String) {
        val box = compose.onNode(field).fetchSemanticsNode()
        val words = compose.onNode(hasText(label) and hasAnyAncestor(owner), useUnmergedTree = true)
            .fetchSemanticsNode()
        // A label above the field starts 4 dp in, and one on the field's own line 16 dp in.
        val limit = with(box.layoutInfo.density) { 8.dp.toPx() }
        assertTrue("$label is not above its field", words.positionInRoot.x - box.positionInRoot.x < limit)
    }

    private fun assertStaysAboveTheKeyboard(matcher: SemanticsMatcher) {
        val field = compose.onNode(matcher)
        val view = (field.fetchSemanticsNode().root as ViewRootForTest).view
        val screen = compose.onNodeWithTag(EDITOR).fetchSemanticsNode().size.height

        field.performClick()

        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(view) > 0 }
        awaitInSight(matcher, view, screen)

        // Typed at the end until the name takes another line, which is when a box too tall to show whole
        // could take the cursor out of sight.
        val length = field.fetchSemanticsNode().config[SemanticsProperties.EditableText].length
        field.performTextInputSelection(TextRange(length))
        field.performTextInput(" and for everyone who has moved away from the street since last spring")
        instrumentation.uiAutomation.waitForIdle(1_500L, TIMEOUT_MILLIS)
        awaitInSight(matcher, view, screen)

        // A keyboard left up would take the next test's Back.
        field.performImeAction()
        compose.waitUntil(TIMEOUT_MILLIS) { imeHeight(view) == 0 }
        instrumentation.uiAutomation.waitForIdle(SETTLE_MILLIS, TIMEOUT_MILLIS)
    }

    /**
     * A field that fits between the top of its scrolling column and the keyboard shows whole. A taller one
     * cannot, so the line with the cursor has to show.
     */
    private fun awaitInSight(matcher: SemanticsMatcher, view: View, screen: Int) {
        val field = compose.onNode(matcher)
        val column = compose.onNode(hasScrollAction() and hasAnyDescendant(matcher))
        compose.waitUntil(TIMEOUT_MILLIS) {
            val node = field.fetchSemanticsNode()
            val shown = column.fetchSemanticsNode().boundsInRoot
            val keyboardTop = (screen - imeHeight(view)).toFloat()
            val end = minOf(shown.bottom, keyboardTop)
            if (node.size.height <= end - shown.top) {
                node.positionInRoot.y + node.size.height <= keyboardTop &&
                    node.boundsInRoot.height >= node.size.height - 1
            } else {
                val text = layout(field)
                val cursor = text.getCursorRect(node.config[SemanticsProperties.TextSelectionRange].end)
                // The text ends one content padding above the lower edge of the field.
                val padding = with(node.layoutInfo.density) { 16.dp.toPx() }
                val textTop = node.positionInRoot.y + node.size.height - padding - text.size.height
                textTop + cursor.top >= shown.top - 1 && textTop + cursor.bottom <= end + 1
            }
        }
    }
}
