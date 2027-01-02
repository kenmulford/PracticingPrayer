package com.multithreadedllc.prayercards

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

private const val TIMEOUT_MILLIS = 10_000L

/** What an open editor, Quick Add and Prayer Time keep through a recreated activity and a fold. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class EditorRestoreTests {
    companion object {
        @get:ClassRule
        @JvmStatic
        val phoneWindow = PhoneWindowRule()
    }

    private val app = SeededAppRule()
    private val fold = FoldHelper()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(fold).around(app)

    private val compose get() = app.compose

    // The name of the running test, which the rule's prayer carries.
    private val testName get() = app.prayer.substringAfter(' ')

    private val services
        get() = (instrumentation.targetContext.applicationContext as PracticingPrayerApplication).services

    private val database: PrayerDatabase get() = checkNotNull(services.database)

    private val inDialog = hasAnyAncestor(isDialog())

    @Test
    fun anUnprotectedEditorKeepsItsTypedTextAndOpenPickerThroughRecreation() {
        app.awaitHome()
        val typed = typeInANewPrayer()

        typed.stayThrough(::recreate)
    }

    @Test
    fun anUnprotectedEditorKeepsItsTypedTextAndOpenPickerThroughFoldingAndUnfolding() {
        app.awaitHome()
        fold.hold(Posture.Flat)
        val typed = typeInANewPrayer()

        typed.stayThrough {
            fold.hold(Posture.Closed)
            typed.assertPickerShown()
            fold.hold(Posture.Flat)
        }
    }

    @Test
    fun aProtectedEditorStaysOpenWithItsTextAndPickerThroughRecreation() {
        app.awaitHome()
        val typed = typeInAProtectedPrayer()

        typed.stayThrough(::recreate)
    }

    // Folds only part of the way, because a closed foldable can sleep, and the lock then closes the editor.
    @Test
    fun aProtectedEditorStaysOpenWithItsTextAndPickerThroughHalfFoldingAndUnfolding() {
        app.awaitHome()
        fold.hold(Posture.Flat)
        val typed = typeInAProtectedPrayer()

        typed.stayThrough {
            fold.hold(Posture.Level)
            typed.assertPickerShown()
            fold.hold(Posture.Flat)
        }
    }

    @Test
    fun quickAddKeepsItsChoicesPrayersAndOpenPickerThroughRecreation() {
        app.awaitHome()

        quickAddStaysThrough(::recreate)
    }

    @Test
    fun quickAddKeepsItsChoicesPrayersAndOpenPickerThroughFoldingAndUnfolding() {
        app.awaitHome()
        fold.hold(Posture.Flat)

        quickAddStaysThrough {
            fold.hold(Posture.Closed)
            fold.hold(Posture.Flat)
        }
    }

    @Test
    fun aPrayerTimeSessionStaysThroughRecreation() {
        app.awaitHome()
        startPrayerTime()
        val session = services.prayerSession.value

        recreate()

        assertPrayerTimeShown()
        assertSame(session, services.prayerSession.value)
    }

    @Test
    fun aPrayerTimeSessionStaysThroughFoldingAndUnfolding() {
        app.awaitHome()
        fold.hold(Posture.Flat)
        startPrayerTime()
        val session = services.prayerSession.value

        fold.hold(Posture.Closed)
        assertPrayerTimeShown()
        fold.hold(Posture.Flat)

        assertPrayerTimeShown()
        assertSame(session, services.prayerSession.value)
    }

    @Test
    fun aTypedBackupPassphraseStaysThroughRecreation() {
        CardMutations(database, AppPreferences(MemoryStore())).create(
            CardDraft("Locked card $testName", protectionMode = CardProtectionMode.LockedVisible),
            LocalDateTime.now(),
        )
        app.awaitHome()
        compose.onNode(app.destination(R.string.settings)).performClick()
        click(hasText(app.string(R.string.backup_and_restore)) and hasClickAction())
        click(hasText(app.string(R.string.back_up_now)) and hasClickAction())
        click(hasText(app.string(R.string.protect_with_passphrase)) and hasClickAction())
        type(hasSetTextAction() and inDialog, "Passphrase $testName")

        recreate()

        // Enabled only for a passphrase that is long enough.
        val save = hasText(app.string(R.string.save)) and hasClickAction() and inDialog
        await(save)
        compose.onNode(save).assertIsEnabled()
    }

    @Test
    fun aMessageAfterRecreationIsSpokenInPrayerTimesWindow() {
        app.awaitHome()
        startPrayerTime()

        recreate()
        assertPrayerTimeShown()

        assertSpokenInTheWindowOf(hasContentDescription(app.string(R.string.close_prayer_time)))
    }

    @Test
    fun aMessageAfterRecreationIsSpokenInTheCardPickersWindow() {
        app.awaitHome()
        click(hasContentDescription(app.string(R.string.quick_add)))
        click(hasText(app.string(R.string.existing_card)) and hasClickAction() and inDialog)
        click(
            hasContentDescription(
                compose.activity.getString(R.string.label_and_value, app.string(R.string.card), ""),
                substring = true,
            ) and hasClickAction(),
        )
        await(hasText(app.string(R.string.select_card)))

        recreate()
        await(hasText(app.string(R.string.select_card)))

        assertSpokenInTheWindowOf(hasText(app.string(R.string.select_card)))
    }

    /** That a message posted now goes to a live region of the window that shows [onTop]. */
    private fun assertSpokenInTheWindowOf(onTop: SemanticsMatcher) {
        val message = "Spoken $testName"
        compose.runOnUiThread { HighPriorityAnnouncement.post(message) }
        await(hasContentDescription(message))

        val window = checkNotNull(compose.onNode(onTop).fetchSemanticsNode().root)
        assertSame(window, compose.onNode(hasContentDescription(message)).fetchSemanticsNode().root)
    }

    /** A prayer editor with a typed title, under its tag picker with a typed search. */
    private inner class TypedPrayer(private val title: String, private val search: String) {
        fun assertPickerShown() = await(hasSetTextAction() and hasText(search))

        fun stayThrough(change: () -> Unit) {
            change()
            assertPickerShown()

            click(hasContentDescription(app.string(R.string.navigate_up)) and inDialog)
            compose.waitUntilDoesNotExist(hasText(search), TIMEOUT_MILLIS)
            await(hasSetTextAction() and hasText(title))
        }
    }

    private fun typeInANewPrayer(): TypedPrayer {
        compose.onNode(app.destination(R.string.prayers)).performClick()
        await(hasContentDescription(app.string(R.string.new_prayer)))
        compose.onNode(hasContentDescription(app.string(R.string.new_prayer))).performClick()
        val dialog = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, app.string(R.string.new_prayer))
        await(dialog)
        // A new prayer takes the cursor, so its keyboard is still to come.
        compose.awaitDialogAboveKeyboard(dialog)
        return typeTitleAndSearchTags()
    }

    private fun typeInAProtectedPrayer(): TypedPrayer {
        val preferences = AppPreferences(MemoryStore())
        val card = CardMutations(database, preferences).create(
            CardDraft("Locked card $testName", protectionMode = CardProtectionMode.LockedVisible),
            LocalDateTime.now(),
        )
        val title = "Locked $testName"
        PrayerStore(database).create(PrayerDraft(card.id, title), LocalDateTime.now())
        assertTrue(
            runBlocking {
                withContext(Dispatchers.Main) { services.confidential.authenticate(R.string.show_confidential_cards) }
            },
        )

        compose.onNode(app.destination(R.string.prayers)).performClick()
        await(hasText(title) and hasClickAction())
        compose.onNode(hasText(title) and hasClickAction()).performClick()
        await(hasContentDescription(app.string(R.string.edit_prayer)))
        compose.onNode(hasContentDescription(app.string(R.string.edit_prayer))).performClick()
        return typeTitleAndSearchTags()
    }

    private fun typeTitleAndSearchTags(): TypedPrayer {
        val title = "Typed $testName"
        val search = "Sought $testName"
        type(hasSetTextAction() and hasText(app.string(R.string.title)) and inDialog, title)
        val tags = hasText(app.string(R.string.tags)) and hasClickAction() and inDialog
        await(tags)
        compose.onNode(tags).performScrollTo().performClick()
        type(hasSetTextAction() and hasText(app.string(R.string.search_or_create_tags)), search)
        return TypedPrayer(title, search)
    }

    private fun quickAddStaysThrough(change: () -> Unit) {
        val cardTitle = "Titled $testName"
        val first = "First $testName"
        val second = "Second $testName"
        val newCard = hasText(app.string(R.string.new_card)) and hasClickAction() and inDialog
        click(hasContentDescription(app.string(R.string.quick_add)))
        click(newCard)
        type(hasSetTextAction() and hasText(app.string(R.string.card_title)), cardTitle)
        type(hasSetTextAction() and hasText(app.string(R.string.title)), first)
        val addPrayer = hasText(app.string(R.string.add_prayer)) and hasClickAction() and inDialog
        scrollQuickAddTo(addPrayer)
        click(addPrayer)
        // The only title field that is still empty.
        scrollQuickAddTo(hasSetTextAction() and hasText(app.string(R.string.title)) and hasText(""))
        type(hasSetTextAction() and hasText(app.string(R.string.title)) and hasText(""), second)

        change()

        listOf(cardTitle, first, second).forEach { scrollQuickAddTo(hasText(it)) }
        scrollQuickAddTo(newCard)
        compose.onNode(newCard).assertIsSelected()

        click(hasText(app.string(R.string.existing_card)) and hasClickAction() and inDialog)
        val cardField = hasContentDescription(
            compose.activity.getString(R.string.label_and_value, app.string(R.string.card), ""),
            substring = true,
        ) and hasClickAction()
        click(cardField)
        await(hasText(app.string(R.string.select_card)))

        change()

        await(hasText(app.string(R.string.select_card)))
        click(hasContentDescription(app.string(R.string.navigate_up)) and inDialog)
        compose.waitUntilDoesNotExist(hasText(app.string(R.string.select_card)), TIMEOUT_MILLIS)
        scrollQuickAddTo(hasText(second))
    }

    private fun scrollQuickAddTo(matcher: SemanticsMatcher) {
        val list = hasScrollToNodeAction() and inDialog
        await(list)
        compose.onNode(list).performScrollToNode(matcher)
        compose.waitForIdle()
    }

    private fun startPrayerTime() {
        val items = PrayerStore(database)
            .prayers(PrayerSegment.All, isSessionUnlocked = false, includesArchived = false)
            .filter { it.record.title == app.prayer }
        assertTrue(services.showPrayerTime(items))
        assertPrayerTimeShown()
    }

    private fun assertPrayerTimeShown() {
        await(hasContentDescription(app.string(R.string.close_prayer_time)))
        await(hasText(app.prayer))
    }

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun click(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
        compose.waitForIdle()
    }

    /** Sets the text with no focus, so that no keyboard covers the screen. */
    private fun type(field: SemanticsMatcher, text: String) {
        await(field)
        compose.onNode(field).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(text)) }
        compose.waitForIdle()
    }

    private fun recreate() {
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
    }
}
