package com.multithreadedllc.prayercards.confidential

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.PracticingPrayerApplication
import com.multithreadedllc.prayercards.backup.PassphraseSheet
import com.multithreadedllc.prayercards.backup.Use
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.SchemaUpkeep
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

private const val TIMEOUT = 10_000L
private const val ADD = "Add a card or a collection"
private const val FIELD = "collection-field"

private val addMenu = hasText("New Collection") and hasAnyAncestor(isPopup())
private val editor = hasText("Save") and hasClickAction()
private val editorTitle = hasSetTextAction() and hasText("Title")
private val collectionItem = hasText("Loose Cards") and hasClickAction() and hasAnyAncestor(isPopup())
private val discardQuestion = hasText("Keep Editing")

// By its label, so that a disabled field is found too.
private val passphraseField =
    hasText("Passphrase") and SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)

/**
 * The secure flag of the app's windows. Each test but the last has a database of its own, because
 * another test's protected card would set the flag.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SecureWindowTests {
    @get:Rule
    val compose = createEmptyComposeRule()

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore()).apply { collectionsBannerDismissed = true }
    private val now = LocalDateTime.of(2026, 3, 10, 9, 0)
    private var scenario: ActivityScenario<ComponentActivity>? = null
    private lateinit var activity: ComponentActivity
    private lateinit var services: AppServices

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("SecureWindowTests-${testName.methodName}")

    private val file: File
        get() = directory.resolve("prayer_app.db")

    private val database: PrayerDatabase
        get() = checkNotNull(services.database)

    private val tagName get() = "Tag ${testName.methodName}"

    private val sheet get() = hasText(tagName)

    private val passphrase = TextFieldState()
    private var isSheetShown by mutableStateOf(false)
    private var isChecking by mutableStateOf(false)
    private var isWrong by mutableStateOf(false)
    private var refusals by mutableIntStateOf(0)

    @Before
    fun createServices() {
        directory.deleteRecursively()
        check(directory.mkdirs())
        services = AppServices(
            databasePath = file.path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
        )
        services.notificationAuthorization = FakeNotificationAuthorization()
    }

    @After
    fun closeDatabase() {
        scenario?.close()
        scope.cancel()
        services.database?.close()
        directory.deleteRecursively()
    }

    @Test
    fun aCardProtectedByItsOwnSettingAndAlreadyStoredSecuresEveryWindow() {
        // Stored before the app opens the file, as after an upgrade.
        PrayerDatabase.openOrCreate(file.path).use {
            SchemaUpkeep.runAtLaunch(it)
            card(it, "Hidden", mode = CardProtectionMode.Hidden)
            tag(it)
        }
        open()
        show()

        walkEveryWindow(secure = true)
    }

    @Test
    fun aCardProtectedOnlyByItsCollectionSecuresEveryWindow() {
        open()
        val collections = CollectionStore(database)
        val vault = collections.create("Vault ${testName.methodName}".take(CollectionStore.maxNameLength), now).id
        card(database, "Unprotected", boxId = vault)
        collections.setProtection(vault, true, CardProtectionMode.LockedVisible, now, ownerVerified = false)
        tag(database)
        show()

        walkEveryWindow(secure = true)
    }

    @Test
    fun withNoProtectedCardNoWindowIsSecure() {
        open()
        val collections = CollectionStore(database)
        val empty = collections.create("Empty vault ${testName.methodName}", now).id
        collections.setProtection(empty, true, CardProtectionMode.LockedVisible, now, ownerVerified = false)
        card(database, "Unprotected")
        tag(database)
        show()
        awaitSecure(false)

        walkEveryWindow(secure = false)
    }

    @Test
    fun aDialogOverAnEditorFollowsAChangeAndTheEditorKeepsItsText() {
        open()
        show()
        openCards()
        openEditor()
        typeTitle()
        compose.onNode(hasContentDescription("Close")).performClick()
        awaitSecure(false, editor, discardQuestion)

        val id = card(database, "Locked", mode = CardProtectionMode.LockedVisible)
        awaitSecure(true, editor, discardQuestion)

        CardMutations(database, preferences).delete(id)
        awaitSecure(false, editor, discardQuestion)
        compose.onNode(discardQuestion).performClick()
        compose.waitUntilDoesNotExist(discardQuestion, TIMEOUT)
        assertEquals(typed(), titleText())
    }

    @Test
    fun anOpenMenuFollowsAChange() {
        open()
        show()
        openCards()
        openAddMenu()
        awaitSecure(false, addMenu)

        val id = card(database, "Locked", mode = CardProtectionMode.LockedVisible)
        awaitSecure(true, addMenu)

        CardMutations(database, preferences).delete(id)
        awaitSecure(false, addMenu)
    }

    @Test
    fun theEditorsOpenCollectionMenuFollowsAChange() {
        open()
        show()
        openCards()
        openEditor()
        typeTitle()
        openCollectionMenu()
        awaitSecure(false, editor, collectionItem)

        val id = card(database, "Locked", mode = CardProtectionMode.LockedVisible)
        awaitSecure(true, editor, collectionItem)

        CardMutations(database, preferences).delete(id)
        awaitSecure(false, editor, collectionItem)
        assertEquals(typed(), titleText())
    }

    @Test
    fun anOpenSheetFollowsAChange() {
        open()
        tag(database)
        show()
        openCards()
        openSheet()
        awaitSecure(false, sheet)

        val id = card(database, "Locked", mode = CardProtectionMode.LockedVisible)
        awaitSecure(true, sheet)

        CardMutations(database, preferences).delete(id)
        awaitSecure(false, sheet)
    }

    @Test
    fun theWindowIsSecureUntilTheDatabaseOpensAndWhileItCannot() {
        file.writeBytes(ByteArray(4096) { 0x41 })
        show()
        awaitSecure(true)

        open()

        awaitSecure(true, hasText("Try Again"))
    }

    @Test
    fun theRestoringOverlayIsSecureWithNoProtectedCard() {
        open()
        show()
        awaitSecure(false)

        services.beginRestore()
        awaitSecure(true, hasText("Restoring…"))

        services.endRestoreBeforeSwap()
        awaitSecure(false)
    }

    @Test
    fun withNoProtectedCardOnlyTheProtectBackupDialogIsSecure() {
        showPassphraseSheet(Use.ProtectBackup)
        assertOnlyThePassphraseDialogIsSecure()

        compose.onNode(passphraseField).performTextInput("abc")
        assertOnlyThePassphraseDialogIsSecure()
        compose.onNode(hasContentDescription("Show passphrase")).performClick()
        assertOnlyThePassphraseDialogIsSecure()

        compose.onNode(passphraseField).performImeAction()
        compose.onNode(passphraseField)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "At least 12 characters."))
        assertOnlyThePassphraseDialogIsSecure()

        compose.runOnUiThread { isChecking = true }
        assertOnlyThePassphraseDialogIsSecure()

        closePassphraseSheet()
    }

    @Test
    fun withNoProtectedCardOnlyTheEnterPassphraseDialogIsSecure() {
        showPassphraseSheet(Use.EnterPassphrase)
        assertOnlyThePassphraseDialogIsSecure()

        compose.onNode(passphraseField).performTextInput("abc")
        assertOnlyThePassphraseDialogIsSecure()
        compose.onNode(hasContentDescription("Show passphrase")).performClick()
        assertOnlyThePassphraseDialogIsSecure()

        compose.runOnUiThread { isChecking = true }
        assertOnlyThePassphraseDialogIsSecure()

        compose.runOnUiThread {
            passphrase.clearText()
            isChecking = false
            isWrong = true
            refusals++
        }
        compose.onNode(passphraseField).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Error))
        assertOnlyThePassphraseDialogIsSecure()

        closePassphraseSheet()
    }

    @Test
    fun thePassphraseDialogStaysSecureWhenTheAppsWindowStopsBeingSecure() {
        showPassphraseSheet(Use.EnterPassphrase)

        val id = card(database, "Locked", mode = CardProtectionMode.LockedVisible)
        awaitSecure(true, passphraseField)

        CardMutations(database, preferences).delete(id)
        awaitSecure(false)
        assertOnlyThePassphraseDialogIsSecure()
    }

    /** On the app's own database, so the card is removed again. */
    @Test
    fun theAppsOwnWindowIsSecureFromTheStartOfEachBuild() {
        val application = instrumentation.targetContext.applicationContext as PracticingPrayerApplication
        val app = application.services
        app.notificationAuthorization = FakeNotificationAuthorization()
        runBlocking { withTimeout(TIMEOUT) { app.openIfNeeded().join() } }
        val cards = CardMutations(checkNotNull(app.database), app.preferences)
        val id = cards.create(
            CardDraft("Secure window ${testName.methodName}", protectionMode = CardProtectionMode.Hidden),
            now,
        ).id
        val atStart = mutableListOf<Boolean>()
        val starts = onEachStart { atStart += it.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 }
        try {
            compose.waitUntil("the card is read", TIMEOUT) { app.secureWindow.value }
            application.registerActivityLifecycleCallbacks(starts)

            ActivityScenario.launch(MainActivity::class.java).use { it.recreate() }

            assertEquals(listOf(true, true), atStart)
        } finally {
            application.unregisterActivityLifecycleCallbacks(starts)
            cards.delete(id)
        }
    }

    private fun onEachStart(started: (MainActivity) -> Unit) = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            if (activity is MainActivity) started(activity)
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    private fun open() = runBlocking { withTimeout(TIMEOUT) { services.open().join() } }

    /**
     * Composed here, because the app offers Protect Backup only when the phone holds protected cards. The
     * sheet opens after the app's window stopped being secure, so that the dialog gets no flag from it.
     */
    private fun showPassphraseSheet(use: Use) {
        open()
        card(database, "Unprotected")
        scenario = ActivityScenario.launch(ComponentActivity::class.java).also { launched ->
            launched.onActivity {
                activity = it
                it.setSecureContent(services.secureWindow) {
                    PracticingPrayerTheme {
                        if (isSheetShown) {
                            PassphraseSheet(
                                use,
                                passphrase,
                                onConfirm = {},
                                onClose = { isSheetShown = false },
                                isChecking = isChecking,
                                isWrongPassphrase = isWrong,
                                refusals = refusals,
                            )
                        }
                    }
                }
            }
        }
        awaitSecure(false)
        compose.runOnUiThread { isSheetShown = true }
        compose.waitUntilAtLeastOneExists(passphraseField, TIMEOUT)
    }

    private fun assertOnlyThePassphraseDialogIsSecure() {
        compose.waitForIdle()
        assertTrue("the passphrase dialog is not secure", windowIsSecure(passphraseField))
        assertFalse("the app's window is secure", compose.runOnUiThread { activity.window.decorView.isSecure() })
    }

    private fun closePassphraseSheet() {
        compose.onNode(hasContentDescription("Close")).performClick()
        compose.waitUntilDoesNotExist(passphraseField, TIMEOUT)
        assertFalse("the app's window is secure", compose.runOnUiThread { activity.window.decorView.isSecure() })
    }

    private fun show() {
        scenario = ActivityScenario.launch(ComponentActivity::class.java).also { launched ->
            launched.onActivity {
                activity = it
                it.setSecureContent(services.secureWindow) { PracticingPrayerTheme { AppShell(services) } }
            }
        }
    }

    private fun card(
        database: PrayerDatabase,
        title: String,
        boxId: Long = 0,
        mode: CardProtectionMode = CardProtectionMode.Unprotected,
    ): Long = CardMutations(database, preferences)
        .create(CardDraft("$title ${testName.methodName}", boxId, mode), now)
        .id

    private fun tag(database: PrayerDatabase) {
        TagStore(database).createTag(tagName, "#1F6E8C", now)
    }

    /** Opens a menu, an editor's dialog, that dialog's menu and a sheet in turn. */
    private fun walkEveryWindow(secure: Boolean) {
        openCards()
        openAddMenu()
        awaitSecure(secure, addMenu)

        compose.onNode(hasText("New Card") and hasAnyAncestor(isPopup())).performClick()
        awaitSecure(secure, editor)
        openCollectionMenu()
        awaitSecure(secure, editor, collectionItem)
        compose.onNode(collectionItem).performClick()
        compose.waitUntilDoesNotExist(collectionItem, TIMEOUT)
        compose.onNode(hasContentDescription("Close")).performClick()
        compose.waitUntilDoesNotExist(editor, TIMEOUT)

        openSheet()
        awaitSecure(secure, sheet)
    }

    private fun openCards() {
        val cards = hasText("Cards") and isSelectable()
        compose.waitUntilAtLeastOneExists(cards, TIMEOUT)
        compose.onNode(cards).performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription(ADD), TIMEOUT)
    }

    private fun openAddMenu() {
        compose.onNode(hasContentDescription(ADD)).performClick()
        compose.waitUntilAtLeastOneExists(addMenu, TIMEOUT)
    }

    private fun openEditor() {
        openAddMenu()
        compose.onNode(hasText("New Card") and hasAnyAncestor(isPopup())).performClick()
        compose.waitUntilAtLeastOneExists(editorTitle, TIMEOUT)
    }

    private fun openCollectionMenu() {
        compose.waitUntilAtLeastOneExists(hasTestTag(FIELD) and hasText("Loose Cards"), TIMEOUT)
        compose.onNode(hasTestTag(FIELD)).performScrollTo().performClick()
        compose.waitUntilAtLeastOneExists(collectionItem, TIMEOUT)
    }

    private fun openSheet() {
        val filter = hasContentDescription("Filter") and isEnabled()
        compose.waitUntilAtLeastOneExists(filter, TIMEOUT)
        compose.onNode(filter).performClick()
        compose.waitUntilAtLeastOneExists(sheet, TIMEOUT)
    }

    private fun typed() = "Typed ${testName.methodName}"

    private fun typeTitle() {
        compose.onNode(editorTitle).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(typed())) }
        compose.waitForIdle()
    }

    private fun titleText(): String =
        compose.onNode(editorTitle).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun View.isSecure(): Boolean =
        (rootView.layoutParams as WindowManager.LayoutParams).flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    private fun windowIsSecure(node: SemanticsMatcher): Boolean {
        val root = compose.onNode(node).fetchSemanticsNode().root as ViewRootForTest
        return compose.runOnUiThread { root.view.isSecure() }
    }

    /** Waits until the main window, and the window that holds each of [others], is [secure]. */
    private fun awaitSecure(secure: Boolean, vararg others: SemanticsMatcher) {
        others.forEach { compose.waitUntilAtLeastOneExists(it, TIMEOUT) }
        compose.waitUntil("secure is $secure in every window", TIMEOUT) {
            compose.runOnUiThread { activity.window.decorView.isSecure() } == secure &&
                others.all { windowIsSecure(it) == secure }
        }
    }
}
