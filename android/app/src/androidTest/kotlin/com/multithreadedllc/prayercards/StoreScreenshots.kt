package com.multithreadedllc.prayercards

import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multithreadedllc.prayercards.cards.openPaneCard
import com.multithreadedllc.prayercards.cards.openPaneCollection
import com.multithreadedllc.prayercards.prayerkit.cards.CardDraft
import com.multithreadedllc.prayercards.prayerkit.cards.CardMutations
import com.multithreadedllc.prayercards.prayerkit.cards.CollectionStore
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerInteractionRecorder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddPrayer
import com.multithreadedllc.prayercards.prayerkit.prayers.QuickAddSaver
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith

/** Marks the class that captures the store images, which Gradle's test runs leave out by `notAnnotation`. */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.CLASS)
annotation class StoreCapture

private const val TIMEOUT_MILLIS = 30_000L

// The keyboard, the status bar and a window that opens are drawn by others, which Compose does not wait for.
private const val SETTLE_MILLIS = 2_000L

private const val COLLECTION = "Personal"
private const val CARD = "Family & Health"
private const val TAG = "Family"
private const val TAGGED_PRAYER = "Mom's recovery from knee surgery"
private const val PRAYER = "Wisdom for the job transition"
private const val PRAYER_DETAILS = "The new role starts in April. Praying for confidence in the learning curve " +
    "and discernment about which opportunities to pursue."

/**
 * One run of `android/scripts/store-screenshots.sh`, which clears the app's data and sets the window, the night
 * mode and the status bar first. The run captures the screens that fit them into `files/store-screenshots`.
 */
@StoreCapture
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class StoreScreenshots {
    private val compose = createAndroidComposeRule<MainActivity>()

    private val services
        get() = (instrumentation.targetContext.applicationContext as PracticingPrayerApplication).services

    private val directory = instrumentation.targetContext.filesDir.resolve("store-screenshots")

    // Before the activity launches, so that no screen shows an empty database.
    private val seeded = object : ExternalResource() {
        override fun before() = seed(LocalDateTime.now())
    }

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(seeded).around(compose)

    @Test
    fun capture() {
        directory.mkdirs()
        await(destination(R.string.home))
        val configuration = compose.activity.resources.configuration
        val isLight = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
        val isWide = configuration.screenWidthDp >= TWO_PANE_DP

        if (isLight) {
            await(hasText(string(R.string.last_prayed_today)))
            capture("01-home")
        }
        click(destination(R.string.cards))
        compose.openPaneCollection(COLLECTION, CARD)
        if (isLight || !isWide) capture("02-collection")
        if (isLight || isWide) {
            compose.openPaneCard(CARD)
            await(row(TAGGED_PRAYER))
            capture("03-card")
        }
        if (isLight) {
            click(destination(R.string.prayers))
            await(row(PRAYER))
            // Two panes show the list beside the prayer, in the next image.
            if (!isWide) capture("04-prayers")
            click(row(PRAYER))
            await(hasText(PRAYER_DETAILS))
            capture("05-prayer")
        }
        capturePrayerTime()
        if (isLight) {
            click(destination(R.string.tags))
            await(row(TAG))
            if (isWide) {
                click(row(TAG))
                await(row(TAGGED_PRAYER))
            }
            capture("07-tags")
            click(destination(R.string.home))
            click(hasContentDescription(string(R.string.quick_add)) and hasClickAction())
            await(hasSetTextAction())
            capture("08-quick-add")
        }
    }

    private fun capturePrayerTime() {
        click(destination(R.string.home))
        click(hasText(string(R.string.prayer_time)) and hasClickAction())
        val allPrayers = hasText(string(R.string.all_prayers)) and hasClickAction()
        await(allPrayers)
        compose.onNode(allPrayers).performScrollTo().performClick()
        // A phone turns to landscape, and Compose waits without a limit for a frame of a window that goes away.
        awaitSettledActivity()
        val close = hasContentDescription(string(R.string.close_prayer_time))
        await(close)
        capture("06-prayer-time")
        click(close)
        awaitSettledActivity()
    }

    private fun capture(name: String) {
        // Reading semantics is no use of the device, whose screen would turn itself off.
        shell("input keyevent KEYCODE_WAKEUP")
        awaitSettledActivity()
        // A secure window is captured blank.
        compose.waitUntil("$name: the window stayed secure", TIMEOUT_MILLIS) { !services.secureWindow.value }
        compose.waitForIdle()
        SystemClock.sleep(SETTLE_MILLIS)
        // The test drives the frames, so what the keyboard or a bar changed meanwhile is not drawn yet.
        compose.waitForIdle()
        compose.waitUntil("$name: another window is in front", TIMEOUT_MILLIS) {
            instrumentation.uiAutomation.rootInActiveWindow?.packageName?.toString() ==
                instrumentation.targetContext.packageName
        }
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot()) { "$name: no screenshot" }
        directory.resolve("$name.jpg").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.JPEG, 100, it)) { "$name: not written" }
        }
    }

    private fun string(id: Int) = instrumentation.targetContext.getString(id)

    private fun destination(label: Int) = hasText(string(label)) and isSelectable()

    private fun row(title: String) = hasText(title) and hasClickAction()

    private fun await(matcher: SemanticsMatcher) = compose.waitUntilAtLeastOneExists(matcher, TIMEOUT_MILLIS)

    private fun click(matcher: SemanticsMatcher) {
        await(matcher)
        compose.onNode(matcher).performClick()
    }

    // Every date is counted back from [now], so that the screens show the same recency on any day.
    private fun seed(now: LocalDateTime) {
        runBlocking { withTimeout(TIMEOUT_MILLIS) { services.openIfNeeded().join() } }
        val database = checkNotNull(services.database)
        val preferences = services.preferences
        preferences.collectionsBannerDismissed = true
        // Otherwise text on the clipboard brings up the question about a shared prayer.
        preferences.shareHandoffPrompted = true

        val weekAgo = now.minusDays(7)
        val twoWeeksAgo = now.minusDays(14)
        val monthAgo = now.minusDays(30)
        val threeMonthsAgo = now.minusDays(90)
        val answeredAt = now.minusDays(10)

        val collections = CollectionStore(database)
        val personal = collections.create(COLLECTION, threeMonthsAgo).id
        val ministry = collections.create("Ministry", threeMonthsAgo).id

        val cards = CardMutations(database, preferences)
        val family = cards.create(CardDraft(CARD, personal), threeMonthsAgo).id
        cards.setFavorite(family, true, threeMonthsAgo)
        val career = cards.create(CardDraft("Career & Purpose", ministry), twoWeeksAgo).id
        val gratitude = cards.create(CardDraft("Gratitude", personal), monthAgo).id

        val tags = TagStore(database)
        fun tag(name: String, color: String) = tags.createTag(name, color, threeMonthsAgo).id
        val familyTag = tag(TAG, "#B84040")
        val health = tag("Health", "#1E7870")
        val work = tag("Work", "#2E5A9A")
        val guidance = tag("Guidance", "#663C8C")
        val thanks = tag("Gratitude", "#B35A20")

        val prayers = PrayerStore(database)
        fun add(card: Long, created: LocalDateTime, title: String, details: String, vararg tagIds: Long): Long =
            prayers.create(PrayerDraft(card, title, details, tagIds.toList()), created)

        val mom = add(
            family,
            threeMonthsAgo,
            TAGGED_PRAYER,
            "She had surgery last Tuesday. Praying for a smooth recovery and that physical therapy goes well. " +
                "The doctor says 6-8 weeks for full mobility.",
            familyTag,
            health,
        )
        val sarah = add(
            family,
            threeMonthsAgo,
            "Peace for Sarah during finals",
            "She's been so stressed with exams coming up. Praying she finds rest and clarity, and remembers " +
                "how capable she is.",
            familyTag,
        )
        val dad = add(
            family,
            threeMonthsAgo,
            "Strength for Dad during treatment",
            "Grateful the prognosis is good. Praying for endurance through the remaining rounds and for the " +
                "whole family's peace.",
            health,
            familyTag,
        )
        val wisdom = add(career, twoWeeksAgo, PRAYER, PRAYER_DETAILS, work, guidance)
        val direction = add(
            career,
            twoWeeksAgo,
            "Direction for the ministry opportunity",
            "The youth group asked me to lead a small group this fall. Praying about whether this is the right " +
                "season to say yes.",
            guidance,
        )
        val community = add(
            gratitude,
            monthAgo,
            "Thankful for our new church community",
            "We've felt so welcomed since joining. Grateful for the connections and friendships forming. " +
                "Praying we can give back and serve.",
            thanks,
        )
        prayers.markAnswered(dad, answeredDate = answeredAt, now = answeredAt)

        // Saved as Quick Add saves, which makes the app's own "Quick Add" card.
        val quickCard = QuickAddSaver(database)
            .saveToSystemCard(listOf(QuickAddPrayer("Safe travels for the mission trip team")), weekAgo)
            .cardId
        val travels = prayers.prayers(quickCard).single().record.id

        val recorder = PrayerInteractionRecorder(database)
        recorder.recordPrayed(listOf(community), twoWeeksAgo)
        recorder.recordPrayed(listOf(mom, sarah, travels), weekAgo)
        recorder.recordPrayed(listOf(wisdom, direction), now)
    }
}
