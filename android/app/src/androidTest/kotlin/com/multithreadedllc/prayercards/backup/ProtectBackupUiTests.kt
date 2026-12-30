package com.multithreadedllc.prayercards.backup

import android.net.Uri
import android.os.Bundle
import android.util.SparseArray
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.AppServices
import com.multithreadedllc.prayercards.AppShell
import com.multithreadedllc.prayercards.MemoryStore
import com.multithreadedllc.prayercards.NoReminders
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.WithoutKeyboard
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.notifications.FakeNotificationAuthorization
import com.multithreadedllc.prayercards.prayerkit.backup.BackupArchive
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialBackupCrypto
import com.multithreadedllc.prayercards.prayerkit.backup.ConfidentialExportPayload
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.CardProtectionMode
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.pressSystemBack
import com.multithreadedllc.prayercards.settings.DiagnosticLog
import com.multithreadedllc.prayercards.ui.theme.PracticingPrayerTheme
import java.io.File
import java.time.LocalDateTime
import java.util.zip.ZipFile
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

private const val TIMEOUT_MILLIS = 10_000L
private const val PASSPHRASE = "Protect backup ui test passphrase"

/** Everything that the activity would write when the system asks it to save its state. */
internal fun AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>.savedState(): String {
    val bundle = Bundle()
    activityRule.scenario.onActivity { instrumentation.callActivityOnSaveInstanceState(it, bundle) }
    return flattened(bundle)
}

@Suppress("DEPRECATION")
private fun flattened(value: Any?): String = when (value) {
    is Bundle -> value.keySet().joinToString { "$it=${flattened(value.get(it))}" }
    is Map<*, *> -> value.entries.joinToString { "${flattened(it.key)}=${flattened(it.value)}" }
    is Iterable<*> -> value.joinToString { flattened(it) }
    is Array<*> -> value.joinToString { flattened(it) }
    is SparseArray<*> -> (0 until value.size()).joinToString { flattened(value.valueAt(it)) }
    else -> value.toString()
}

/**
 * Protect with a Passphrase through the app, over a database of the test's own whose protected card carries
 * the test's name. It is deleted afterwards, so no other test is asked about protected cards.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ProtectBackupUiTests {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val testName = TestName()

    private val scope = CoroutineScope(SupervisorJob())
    private val preferences = AppPreferences(MemoryStore())
    private val picker = SavePicker()
    private lateinit var services: AppServices

    private val directory: File
        get() = instrumentation.targetContext.cacheDir.resolve("ProtectBackupUiTests-${testName.methodName}")

    private val copies: File
        get() = instrumentation.targetContext.cacheDir.resolve("Backups")

    private val cardName: String
        get() = "Guarded ${testName.methodName}"

    @Before
    fun showTheAppWithAProtectedCard() {
        directory.deleteRecursively()
        directory.mkdirs()
        services = AppServices(
            databasePath = directory.resolve("prayer_app.db").path,
            scope = scope,
            preferences = preferences,
            diagnosticLog = DiagnosticLog(directory),
            reminderCenter = { NoReminders },
            isOnboardingSuppressed = true,
        )
        services.notificationAuthorization = FakeNotificationAuthorization()
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        CardMutations(checkNotNull(services.database), preferences).create(
            CardDraft(cardName, protectionMode = CardProtectionMode.LockedVisible),
            LocalDateTime.now(),
        )
        compose.activityRule.scenario.onActivity { it.setContent(content = app) }
        compose.waitForIdle()
    }

    @After
    fun deleteTheDatabase() {
        scope.cancel()
        services.database?.close()
        directory.deleteRecursively()
    }

    // One value for every setContent, because saved state is restored by where the content is set from.
    private val app: @Composable () -> Unit = { Shell() }

    // With no on-screen keyboard, so that the first Back is the dialog's own.
    @Composable
    private fun Shell() = WithoutKeyboard {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
            PracticingPrayerTheme { AppShell(services) }
        }
    }

    private fun string(id: Int) = compose.activity.getString(id)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun button(label: Int) = compose.onNode(hasText(string(label)) and hasClickAction())

    private fun backUpNow() = button(R.string.back_up_now)

    private fun field() = compose.onNode(hasSetTextAction())

    private fun dialogTitle() = hasText(string(R.string.protect_backup))

    private fun openPassphraseDialog() {
        backUpNow().performClick()
        compose.waitUntilAtLeastOneExists(
            hasText(string(R.string.backup_includes_confidential_cards)),
            TIMEOUT_MILLIS,
        )
        button(R.string.protect_with_passphrase).performClick()
        compose.waitUntilAtLeastOneExists(dialogTitle(), TIMEOUT_MILLIS)
    }

    private fun openPageFromHome() {
        compose.onNode(destination(R.string.home)).assertIsSelected()
        compose.onNode(destination(R.string.settings)).performClick()
        compose.waitForIdle()
        compose.onNode(hasText(string(R.string.backup_and_restore)) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun awaitTheButton() {
        val button = hasText(string(R.string.back_up_now)) and hasClickAction() and isEnabled()
        compose.waitUntilAtLeastOneExists(button, TIMEOUT_MILLIS)
    }

    private fun assertNothingWasSaved() {
        backUpNow().assertIsEnabled()
        assertTrue(picker.names.isEmpty())
        assertEquals(emptyList<String>(), copies.list().orEmpty().toList())
    }

    private fun assertAnEmptyHiddenField() {
        field().assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
        compose.onNodeWithContentDescription(string(R.string.show_passphrase)).assertIsDisplayed()
        button(R.string.save).assertIsNotEnabled()
    }

    @Test
    fun protectingABackupSavesNoProtectedCardInTheDatabaseAndEncryptsThemBesideIt() {
        openPageFromHome()
        openPassphraseDialog()
        field().performTextInput(PASSPHRASE)

        button(R.string.save).performClick()
        compose.waitUntil(TIMEOUT_MILLIS) { picker.names.isNotEmpty() }

        compose.onNode(dialogTitle()).assertDoesNotExist()
        backUpNow().assertIsNotEnabled()
        assertTrue(picker.names.single(), picker.names.single().endsWith(".pcrd"))

        val target = directory.resolve("picked.pcrd").apply { createNewFile() }
        compose.runOnUiThread { picker.answer(Uri.fromFile(target)) }
        awaitTheButton()

        val blob = checkNotNull(BackupArchive.inspect(target).confidentialPayload)
        val payload = ConfidentialExportPayload.fromJSON(ConfidentialBackupCrypto.decrypt(blob, PASSPHRASE))
        assertEquals(listOf(cardName), payload.cards.map { it.title })

        val copy = directory.resolve("inside.db")
        ZipFile(target).use { zip ->
            zip.getInputStream(zip.getEntry(BackupArchive.databaseEntry)).use { entry ->
                copy.outputStream().use { entry.copyTo(it) }
            }
        }
        val cards = PrayerDatabase(copy.path).use { database -> database.read { PrayerCardRecord.fetchAll(it) } }
        assertFalse(cards.any { it.title == cardName })
        assertTrue(cards.all { it.protectionMode == null || it.protectionMode == CardProtectionMode.Unprotected })
        assertEquals(emptyList<String>(), copies.list().orEmpty().toList())
    }

    @Test
    fun closeAndBackSaveNothingAndTheNextOpeningIsEmptyAndHidden() {
        openPageFromHome()

        listOf<() -> Unit>(
            { compose.onNodeWithContentDescription(string(R.string.close)).performClick() },
            { compose.pressSystemBack() },
        ).forEach { leave ->
            openPassphraseDialog()
            assertAnEmptyHiddenField()
            field().performTextInput(PASSPHRASE)
            compose.onNodeWithContentDescription(string(R.string.show_passphrase)).performClick()
            compose.waitUntil(TIMEOUT_MILLIS) { !compose.activity.hasWindowFocus() }

            leave()

            compose.waitUntilDoesNotExist(dialogTitle(), TIMEOUT_MILLIS)
            compose.onNodeWithText(string(R.string.discard_changes)).assertDoesNotExist()
            assertNothingWasSaved()
        }
        openPassphraseDialog()
        assertAnEmptyHiddenField()
    }

    @Test
    fun aStopAndARecreationKeepTheDialogItsTextAndItsShownChoiceAndSaveNoPassphrase() {
        openPageFromHome()
        openPassphraseDialog()
        field().performTextInput(PASSPHRASE)
        compose.onNodeWithContentDescription(string(R.string.show_passphrase)).performClick()

        fun assertKept() {
            compose.onNode(dialogTitle()).assertIsDisplayed()
            compose.onNodeWithContentDescription(string(R.string.hide_passphrase)).assertIsDisplayed()
            field().assert(
                SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(PASSPHRASE)),
            )
        }

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        assertKept()

        val saved = compose.savedState()
        // The shown choice is saved, so the search reaches the values of the screen.
        assertTrue(saved, "MutableState" in saved)
        assertFalse(PASSPHRASE in saved)

        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity { activity -> activity.setContent(content = app) }
        compose.waitUntilAtLeastOneExists(dialogTitle(), TIMEOUT_MILLIS)
        assertKept()
    }
}
