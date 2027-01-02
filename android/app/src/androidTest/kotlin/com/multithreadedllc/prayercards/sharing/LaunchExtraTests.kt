package com.multithreadedllc.prayercards.sharing

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.net.Uri
import android.os.BadParcelableException
import android.os.Bundle
import android.os.Parcel
import android.os.Parcelable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.MainActivity
import com.multithreadedllc.prayercards.R
import com.multithreadedllc.prayercards.backup.BackupExportFlow
import com.multithreadedllc.prayercards.backup.BackupPhase
import com.multithreadedllc.prayercards.backup.RestoreFlow
import com.multithreadedllc.prayercards.backup.RestoreStep
import com.multithreadedllc.prayercards.instrumentation
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.data.PrayerCardRecord
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareCodec
import com.multithreadedllc.prayercards.prayerkit.sharing.ShareEncoding
import com.multithreadedllc.prayercards.prayerkit.sharing.SharePayload
import com.multithreadedllc.prayercards.prayerkit.sharing.SharedPrayer
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val PLAIN_TEXT = "text/plain"
private const val CARD_TITLE = "Prayer List"

/** A class of the test's own, which [unloadableExtras] renames to one that no APK holds. */
class ForeignExtra : Parcelable {
    override fun describeContents() = 0

    override fun writeToParcel(dest: Parcel, flags: Int) = dest.writeInt(0)

    companion object {
        @JvmField
        val CREATOR = object : Parcelable.Creator<ForeignExtra> {
            override fun createFromParcel(source: Parcel) = ForeignExtra().also { source.readInt() }

            override fun newArray(size: Int) = arrayOfNulls<ForeignExtra>(size)
        }
    }
}

/** Takes what a view model of the activity is given as its saved values. */
class HandleHolder(val savedState: SavedStateHandle) : ViewModel()

/**
 * Extras that hold, under [key], a value of a class that the app cannot load, as another app's intent can.
 * The test APK's classes load in the app's process, so the class is renamed in the parcel's bytes.
 */
private fun unloadableExtras(key: String): Bundle {
    val written = Parcel.obtain()
    val renamed = Parcel.obtain()
    val extras = try {
        written.writeBundle(Bundle().apply { putParcelable(key, ForeignExtra()) })
        val bytes = written.marshall()
        // A parcel holds a class name as UTF-16.
        val name = ForeignExtra::class.java.name
        val from = name.toByteArray(Charsets.UTF_16LE)
        val at = (0..bytes.size - from.size).first { start -> from.indices.all { bytes[start + it] == from[it] } }
        name.replaceFirst("com.", "net.").toByteArray(Charsets.UTF_16LE).copyInto(bytes, at)
        renamed.unmarshall(bytes, 0, bytes.size)
        renamed.setDataPosition(0)
        checkNotNull(renamed.readBundle(ForeignExtra::class.java.classLoader))
    } finally {
        written.recycle()
        renamed.recycle()
    }
    // On a copy, so that the returned extras stay packed and nothing has tried to load the class.
    @Suppress("DEPRECATION")
    assertThrows(BadParcelableException::class.java) { Bundle(extras).get(key) }
    return extras
}

/** Intents to the app's own activity that carry extras which are not the app's. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class LaunchExtraTests : InboundIntentTest() {
    private val pickers = CopyOnWriteArrayList<String>()

    // Answers a file picker as one that was closed, and records that it was asked for.
    private val picker = object : Instrumentation.ActivityMonitor() {
        override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
            val action = intent.action ?: return null
            if (action != Intent.ACTION_CREATE_DOCUMENT && action != Intent.ACTION_OPEN_DOCUMENT) return null
            pickers += action
            return Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null)
        }
    }

    @Before
    fun catchThePickers() {
        instrumentation.addMonitor(picker)
    }

    @After
    fun stopCatchingThePickers() = instrumentation.removeMonitor(picker)

    private fun text(name: String) = "${CARD_TITLE.uppercase()}\n- ${named(name)}"

    private fun textIntent(action: String) = Intent(action).setType(PLAIN_TEXT).setPackage(context.packageName)

    private fun share(name: String) = textIntent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, text(name))

    private fun selection(name: String) =
        textIntent(Intent.ACTION_PROCESS_TEXT).putExtra(Intent.EXTRA_PROCESS_TEXT, text(name))

    private fun link(name: String): Intent {
        val payload = SharePayload.Card(named(name), listOf(SharedPrayer(named("Prayer"), null)))
        val url = (ShareCodec.encode(payload) as ShareEncoding.Link).url
        return Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(context.packageName)
    }

    private fun plainLaunch() = checkNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))

    private fun Intent.withForeignExtra() = putExtras(unloadableExtras("foreign"))

    private fun <T : ViewModel> viewModelOfTheApp(type: Class<T>): T {
        val app = resumed()
        var found: T? = null
        instrumentation.runOnMainSync { found = ViewModelProvider(app)[type] }
        return checkNotNull(found)
    }

    private fun cardCount() = checkNotNull(services.database).read { PrayerCardRecord.fetchAll(it) }.size

    @Test
    fun aShareWithAForeignExtraImportsWithTheAppClosed() {
        assertEquals(emptyList<MainActivity>(), alive())

        send(share("Heal").withForeignExtra())

        awaitImportWith(CARD_TITLE)
    }

    @Test
    fun aSelectionWithAForeignExtraImportsWithTheAppClosed() {
        assertEquals(emptyList<MainActivity>(), alive())

        send(selection("Heal").withForeignExtra())

        awaitImportWith(CARD_TITLE)
    }

    @Test
    fun aLinkWithAForeignExtraImportsWithTheAppClosed() {
        assertEquals(emptyList<MainActivity>(), alive())

        send(link("Linked").withForeignExtra())

        awaitImportWith(named("Linked"))
    }

    @Test
    fun aPlainLaunchWithAForeignExtraOpensTheApp() {
        assertEquals(emptyList<MainActivity>(), alive())

        send(plainLaunch().withForeignExtra())

        awaitHome()
    }

    @Test
    fun theRunningAppTakesEachIntentWithAForeignExtra() {
        val app = launch()

        for ((intent, title) in listOf(
            share("Heal") to CARD_TITLE,
            selection("Guide") to CARD_TITLE,
            link("Linked") to named("Linked"),
        )) {
            send(intent.withForeignExtra())

            awaitImportWith(title)
            closeImport()
            awaitEmptyQueue()
        }
        val delivered = CountDownLatch(1)
        instrumentation.runOnMainSync { app.addOnNewIntentListener { delivered.countDown() } }

        send(plainLaunch().withForeignExtra())

        assertTrue(delivered.await(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS))
        // The activity takes the intent in the same main thread message, so this runs after it has.
        instrumentation.runOnMainSync {}
        awaitHome()
        assertEquals(listOf(app), alive())
    }

    @Test
    fun aShareAndASelectionWhoseTextCannotBeLoadedShowNoText() {
        val intents = listOf(
            textIntent(Intent.ACTION_SEND).putExtras(unloadableExtras(Intent.EXTRA_TEXT)),
            textIntent(Intent.ACTION_PROCESS_TEXT).putExtras(unloadableExtras(Intent.EXTRA_PROCESS_TEXT)),
        )

        for (intent in intents) {
            send(intent)

            awaitError(R.string.no_text_to_save)
            closeError()
            awaitEmptyQueue()
        }
    }

    @Test
    fun noExtraReachesTheSavedValuesOfAViewModel() {
        send(
            plainLaunch()
                .putExtra("awaitedFile", databasePath)
                .putExtra("awaitedPick", true)
                .putExtra("foreign", 1),
        )
        awaitHome()

        assertEquals(emptySet<String>(), viewModelOfTheApp(HandleHolder::class.java).savedState.keys())
    }

    @Test
    fun anAwaitedFileThatNamesTheDatabaseOpensNoSavePickerAndKeepsEveryCard() {
        launch()
        CardMutations(checkNotNull(services.database), services.preferences)
            .create(CardDraft(named("Kept")), LocalDateTime.now())
        val cards = cardCount()
        closeTheApp()

        send(plainLaunch().putExtra("awaitedFile", databasePath))
        awaitHome()
        compose.waitForIdle()

        assertEquals(BackupPhase.Idle, viewModelOfTheApp(BackupExportFlow::class.java).phase.value)
        assertEquals(emptyList<String>(), pickers)
        assertTrue(File(databasePath).exists())

        closeTheApp()
        useServices()
        launch()

        assertEquals(cards, cardCount())
    }

    @Test
    fun anAwaitedPickExtraOpensNoFilePickerAndStartsNoRestore() {
        send(plainLaunch().putExtra("awaitedPick", true))
        awaitHome()
        compose.waitForIdle()

        assertEquals(RestoreStep.Idle, viewModelOfTheApp(RestoreFlow::class.java).step.value)
        assertEquals(emptyList<String>(), pickers)
    }
}
