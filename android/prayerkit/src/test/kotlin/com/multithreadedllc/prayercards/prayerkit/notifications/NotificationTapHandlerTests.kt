package com.multithreadedllc.prayercards.prayerkit.notifications

import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.FakeReminderCenter
import com.multithreadedllc.prayercards.prayerkit.MapStore
import com.multithreadedllc.prayercards.prayerkit.execute
import com.multithreadedllc.prayercards.prayerkit.long
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerDraft
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerListItem
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerReminder
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerSegment
import com.multithreadedllc.prayercards.prayerkit.prayers.PrayerStore
import com.multithreadedllc.prayercards.prayerkit.reminders.ReminderScheduler
import com.multithreadedllc.prayercards.prayerkit.tags.TagStore
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val now = LocalDateTime.of(2025, 3, 1, 12, 0)

/** Daily from 9:00 and created two months before [now], so it is due at [now]. */
private val daily = PrayerReminder(canNotify = true, frequency = PrayerFrequency.Daily, hour = 9, minute = 0)

/** A copy of `long-upgraded.db`, whose prayer 7 is due at [now], and a real rebuild over it. */
private class Rig(private val file: File, val database: PrayerDatabase) {
    val preferences = AppPreferences(MapStore())
    val store = PrayerStore(database)
    val tags = TagStore(database)

    fun rebuild() = ReminderScheduler(database, preferences, FakeReminderCenter(), ZoneOffset.UTC)
        .reconcile(now.toInstant(ZoneOffset.UTC))

    fun execute(sql: String) = database.execute(sql)

    fun addPrayer(
        title: String,
        cardId: Long = 2,
        tagIds: List<Long> = emptyList(),
        reminder: PrayerReminder? = daily,
        created: LocalDateTime = now.minusMonths(2),
    ): Long = store.create(PrayerDraft(cardId, title, tagIds = tagIds, reminder = reminder), created)

    suspend fun offer(handler: NotificationTapHandler = NotificationTapHandler()): List<Long> =
        handler.answerTap(
            prayerId = null,
            rebuild = { rebuild() },
            openDatabase = { database },
            unlock = { error("A tap with no prayer asked to unlock") },
            mayOpen = { true },
        ).offeredIds()

    var unlocks = 0

    /** As [offer], for a tap on [prayerId]'s reminder whose unlock, when asked, answers [passes]. */
    suspend fun answer(
        prayerId: Long?,
        passes: Boolean = true,
        mayOpen: Boolean = true,
        handler: NotificationTapHandler = NotificationTapHandler(),
    ): NotificationTapHandler.Answer = handler.answerTap(
        prayerId = prayerId,
        rebuild = { rebuild() },
        openDatabase = { database },
        unlock = {
            unlocks += 1
            passes
        },
        mayOpen = { mayOpen },
    )

    fun recentlyNotified(): List<Long> =
        NotificationTapHandler.recentlyNotifiedPrayers(database).map { it.record.id }

    fun tagId(): Long = checkNotNull(tags.recentlyNotifiedTagId())

    fun count(sql: String): Long = database.read { it.long(sql) }

    fun tagLinks(prayerId: Long): Long = count(
        "SELECT COUNT(*) FROM PrayerCardTag WHERE PrayerRequestId = $prayerId AND PrayerTagId = ${tagId()}",
    )

    /** A second connection, as the app's after a launch from a tap. */
    fun reopen(): PrayerDatabase = PrayerDatabase(file.path)
}

private fun NotificationTapHandler.Answer.offeredIds(): List<Long> =
    (this as NotificationTapHandler.Answer.Offer).prayers.map { it.record.id }

/** [NotificationTapHandler.answerTap] for a tap whose notification carries no prayer. */
private suspend fun NotificationTapHandler.offerOf(
    rebuild: suspend () -> Unit,
    openDatabase: () -> PrayerDatabase?,
): List<PrayerListItem> = (
    answerTap(
        prayerId = null,
        rebuild = rebuild,
        openDatabase = openDatabase,
        unlock = { error("A tap with no prayer asked to unlock") },
        mayOpen = { true },
    ) as NotificationTapHandler.Answer.Offer
    ).prayers

/** Records whether a block of its own is running. */
private class RecordingDispatcher : CoroutineDispatcher() {
    var isRunning = false
        private set

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        isRunning = true
        try {
            block.run()
        } finally {
            isRunning = false
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationTapHandlerTests {
    private fun withRig(body: suspend Rig.(TestScope) -> Unit) = runTest {
        withContractCopy("long-upgraded.db") { copy ->
            PrayerDatabase(copy.path).use { Rig(copy, it).body(this) }
        }
    }

    @Test
    fun `A tap that launches the app offers a prayer due in the last 24 hours`() = withRig {
        val due = addPrayer("tapLaunch")
        var opened: PrayerDatabase? = null
        try {
            val offered = NotificationTapHandler().offerOf(
                rebuild = {
                    opened = reopen()
                    ReminderScheduler(checkNotNull(opened), preferences, FakeReminderCenter(), ZoneOffset.UTC)
                        .reconcile(now.toInstant(ZoneOffset.UTC))
                },
                openDatabase = { opened },
            )
            assertTrue(due in offered.map { it.record.id })
        } finally {
            opened?.close()
        }
    }

    @Test
    fun `A return from the background offers a prayer that came due after the last rebuild`() {
        for (allowNotifications in listOf(true, false)) {
            withRig {
                preferences.allowNotifications = allowNotifications
                rebuild()
                val due = addPrayer("tapReturn")
                assertTrue("allowNotifications $allowNotifications", due in offer())
            }
        }
    }

    @Test
    fun `A prayer still tagged from an earlier reminder is not offered`() = withRig {
        val threeDaysAgo = now.minusDays(3)
        val earlier = addPrayer(
            "tapEarlier",
            tagIds = listOf(tagId()),
            reminder = daily.copy(frequency = PrayerFrequency.OneTime, dateTicks = threeDaysAgo.ticks),
            created = now.minusDays(5),
        )
        assertTrue(earlier in recentlyNotified())
        assertFalse(earlier in offer())
    }

    @Test
    fun `A tap with nothing due offers nothing`() = withRig {
        execute("UPDATE PrayerRequest SET CanNotify = 0")
        assertEquals(emptyList<Long>(), offer())
    }

    @Test
    fun `A locked card's prayer is never offered`() {
        for (mode in listOf(1, 2)) {
            withRig {
                execute("UPDATE PrayerCard SET ProtectionMode = $mode WHERE Id = 2")
                val locked = addPrayer("tapLocked")
                val unprotected = addPrayer("tapOpen", cardId = 1)

                val offered = offer()

                assertEquals("mode $mode", 1L, tagLinks(locked))
                assertTrue("mode $mode", unprotected in offered)
                assertFalse("mode $mode", locked in offered)
            }
        }
    }

    @Test
    fun aPrayerOfACardLockedByItsCollectionOrArchivedIsNeverOffered() {
        val locked = listOf(
            "UPDATE CardBox SET ProtectAllCards = 1, CardProtectionMode = 1 WHERE Id = 1",
            "UPDATE PrayerCard SET BoxId = 1 WHERE Id = 2",
        )
        val archived = listOf("UPDATE PrayerCard SET BoxId = 2 WHERE Id = 2")
        for (setup in listOf(locked, archived)) {
            withRig {
                preferences.archivedFolderId = 2
                val due = addPrayer("tapBoxed")
                assertTrue("$setup", due in offer())
                setup.forEach(::execute)
                assertFalse("$setup", due in offer())
            }
        }
    }

    @Test
    fun `A taken tap holds imports only when none is on screen`() {
        for (isImportOnScreen in listOf(false, true)) {
            withRig {
                val handler = NotificationTapHandler()
                handler.receiveTap()
                assertEquals(NotificationTapHandler.State(hasPendingTap = true), handler.state.value)

                handler.takeTap(isImportOnScreen)

                assertFalse(handler.state.value.hasPendingTap)
                assertEquals(!isImportOnScreen, handler.state.value.holdsImports)
                offer(handler)
                assertFalse(handler.state.value.holdsImports)
            }
        }
    }

    @Test
    fun `Nothing is offered when the database stops being open during the rebuild`() = withRig { scope ->
        val handler = NotificationTapHandler(StandardTestDispatcher(scope.testScheduler))
        handler.takeTap(isImportOnScreen = false)
        var open: PrayerDatabase? = database
        val release = CompletableDeferred<Unit>()
        var opens = 0
        val offer = scope.async {
            handler.offerOf(rebuild = { release.await() }, openDatabase = { opens += 1; open })
        }
        scope.runCurrent()
        assertTrue(handler.state.value.holdsImports)
        assertEquals(0, opens)

        open = null
        release.complete(Unit)

        assertEquals(emptyList<Any>(), offer.await())
        assertEquals(1, opens)
        assertFalse(handler.state.value.holdsImports)
    }

    @Test
    fun aRebuildThatThrowsReachesTheCallerAndReleasesImports() = withRig {
        val handler = NotificationTapHandler()
        handler.takeTap(isImportOnScreen = false)
        var opens = 0
        val failure = runCatching {
            handler.offerOf(rebuild = { error("rebuild") }, openDatabase = { opens += 1; database })
        }.exceptionOrNull()
        assertNotNull(failure)
        assertEquals("rebuild", failure?.message)
        assertEquals(0, opens)
        assertFalse(handler.state.value.holdsImports)
    }

    @Test
    fun aCancelledCallReleasesImports() = withRig { scope ->
        val handler = NotificationTapHandler(StandardTestDispatcher(scope.testScheduler))
        handler.takeTap(isImportOnScreen = false)
        val offer = scope.launch {
            handler.offerOf(rebuild = { awaitCancellation() }, openDatabase = { database })
        }
        scope.runCurrent()
        assertTrue(handler.state.value.holdsImports)

        offer.cancelAndJoin()

        assertFalse(handler.state.value.holdsImports)
    }

    @Test
    fun theDatabaseIsOpenedAndReadOnTheIoDispatcher() = withRig {
        val dispatcher = RecordingDispatcher()
        val handler = NotificationTapHandler(dispatcher)
        var openedOnIo: Boolean? = null
        handler.offerOf(
            rebuild = {},
            openDatabase = { database.also { openedOnIo = dispatcher.isRunning } },
        )
        assertEquals(true, openedOnIo)
    }

    @Test
    fun aDatabaseReadThatFailsOffersNothing() = withRig {
        rebuild()
        assertEquals(listOf(7L), recentlyNotified())
        execute("UPDATE PrayerRequest SET PrayerFrequency = 9 WHERE Id = 7")
        val offered = NotificationTapHandler().offerOf(rebuild = {}, openDatabase = { database })
        assertEquals(emptyList<Any>(), offered)
    }

    @Test
    fun missingTagYieldsNoPrayers() = withRig {
        execute("DELETE FROM PrayerTag WHERE LOWER(Name) = LOWER('${TagStore.recentlyNotifiedName}')")
        assertNull(tags.recentlyNotifiedTagId())
        assertEquals(emptyList<Long>(), recentlyNotified())
        assertEquals(emptyList<Long>(), offer())
    }

    @Test
    fun tagWithNoPrayersYieldsNone() = withRig {
        tags.seedSystemTags(now)
        assertNotNull(tags.recentlyNotifiedTagId())
        assertEquals(emptyList<Long>(), recentlyNotified())
    }

    @Test
    fun taggedPrayersAreReturned() = withRig {
        tags.seedSystemTags(now)
        val tagId = tagId()
        val b = addPrayer("tapB", tagIds = listOf(tagId), reminder = null)
        val a = addPrayer("tapA", tagIds = listOf(tagId), reminder = null)
        addPrayer("tapUntagged", reminder = null)

        val ids = recentlyNotified()

        assertEquals(listOf(a, b), ids)
        val expected = store.prayers(
            segment = PrayerSegment.Active,
            tagIds = setOf(tagId),
            isSessionUnlocked = false,
            includesArchived = false,
        )
        assertEquals(expected.map { it.record.id }, ids)
    }

    @Test
    fun `A tagged prayer on an archived card is not offered`() = withRig {
        tags.seedSystemTags(now)
        val archived = addPrayer("tapArchived", tagIds = listOf(tagId()), reminder = null)
        assertTrue(archived in recentlyNotified())

        execute("UPDATE PrayerCard SET BoxId = (SELECT Id FROM CardBox WHERE SystemKey = 'archived') WHERE Id = 2")

        assertEquals(1L, tagLinks(archived))
        assertFalse(archived in recentlyNotified())
    }

    @Test
    fun nextClearsTagAfterPrayedWrite() = withRig {
        tags.seedSystemTags(now)
        val tagId = tagId()
        val a = addPrayer("clearA", tagIds = listOf(tagId), reminder = null)
        // On a second card, so one Next leaves it behind.
        val b = addPrayer("clearB", cardId = 1, tagIds = listOf(tagId), reminder = null)
        val (first, second) = recentlyNotified().filter { it == a || it == b }

        database.write { connection ->
            connection.execSQL(
                "INSERT INTO PrayerInteraction (PrayerId, InteractionType, InteractionAt, CreatedAt, UpdatedAt) " +
                    "VALUES ($first, 'Prayed', ${now.ticks}, ${now.ticks}, ${now.ticks})",
            )
            TagStore.removeRecentlyNotified(first, connection)
        }

        assertEquals(1L, count("SELECT COUNT(*) FROM PrayerInteraction WHERE PrayerId = $first"))
        assertEquals(0L, tagLinks(first))
        assertEquals(1L, tagLinks(second))
    }

    @Test
    fun `A tap on a protected prayer unlocks and gives its page`() {
        val protections = listOf(
            listOf("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2"),
            listOf("UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 2"),
            listOf(
                "UPDATE CardBox SET ProtectAllCards = 1, CardProtectionMode = 1 WHERE Id = 1",
                "UPDATE PrayerCard SET BoxId = 1 WHERE Id = 2",
            ),
            listOf(
                "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2",
                "UPDATE PrayerCard SET BoxId = (SELECT Id FROM CardBox WHERE SystemKey = 'archived') WHERE Id = 2",
            ),
        )
        for (setup in protections) {
            withRig {
                val id = addPrayer("tapPage")
                setup.forEach(::execute)

                assertEquals("$setup", NotificationTapHandler.Answer.Page(id), answer(id))
                assertEquals("$setup", 1, unlocks)
            }
        }
    }

    @Test
    fun `A tap on a prayer that is not protected asks no unlock`() = withRig {
        val id = addPrayer("tapPlain", cardId = 1)

        assertTrue(id in answer(id).offeredIds())
        assertEquals(0, unlocks)
    }

    @Test
    fun `A tap on a prayer that is gone asks no unlock`() = withRig {
        val due = addPrayer("tapOther", cardId = 1)

        assertTrue(due in answer(999_999).offeredIds())
        assertEquals(0, unlocks)
    }

    @Test
    fun `A tap on a prayer that cannot be read asks no unlock`() = withRig {
        execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2")
        execute("UPDATE PrayerRequest SET PrayerFrequency = 9 WHERE Id = 7")

        val answer = NotificationTapHandler().answerTap(
            prayerId = 7,
            rebuild = {},
            openDatabase = { database },
            unlock = { error("An unreadable prayer asked to unlock") },
            mayOpen = { true },
        )

        assertEquals(NotificationTapHandler.Answer.Offer(emptyList()), answer)
    }

    @Test
    fun `A cancelled unlock offers only unprotected prayers`() = withRig {
        execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2")
        val locked = addPrayer("tapCancelled")
        val unprotected = addPrayer("tapOpen", cardId = 1)

        val offered = answer(locked, passes = false).offeredIds()

        assertEquals(1, unlocks)
        assertTrue(unprotected in offered)
        assertFalse(locked in offered)
    }

    @Test
    fun `A cancelled unlock with no unprotected prayer tagged offers nothing`() = withRig {
        execute("UPDATE PrayerRequest SET CanNotify = 0")
        execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2")
        val locked = addPrayer("tapCancelled")

        assertEquals(emptyList<Long>(), answer(locked, passes = false).offeredIds())
    }

    @Test
    fun `A passed unlock that may no longer open offers nothing`() = withRig {
        execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2")
        val locked = addPrayer("tapTooLate")
        addPrayer("tapOpen", cardId = 1)

        val answer = answer(locked, mayOpen = false)

        assertEquals(NotificationTapHandler.Answer.Offer(emptyList()), answer)
        assertEquals(1, unlocks)
    }

    @Test
    fun `The unlock comes after the rebuild and holds imports until it ends`() = withRig { scope ->
        execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2")
        val locked = addPrayer("tapHeld")
        val handler = NotificationTapHandler(StandardTestDispatcher(scope.testScheduler))
        handler.takeTap(isImportOnScreen = false)
        val order = mutableListOf<String>()
        val release = CompletableDeferred<Boolean>()
        val answer = scope.async {
            handler.answerTap(
                prayerId = locked,
                rebuild = { order += "rebuild" },
                openDatabase = { database },
                unlock = {
                    order += "unlock"
                    release.await()
                },
                mayOpen = { true },
            )
        }
        scope.runCurrent()
        assertEquals(listOf("rebuild", "unlock"), order)
        assertTrue(handler.state.value.holdsImports)

        release.complete(true)

        assertEquals(NotificationTapHandler.Answer.Page(locked), answer.await())
        assertFalse(handler.state.value.holdsImports)
    }

    @Test
    fun `Nothing is offered when the database stops being open during the unlock`() = withRig {
        execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2")
        val locked = addPrayer("tapClosed")
        addPrayer("tapOpen", cardId = 1)
        var open: PrayerDatabase? = database

        val answer = NotificationTapHandler().answerTap(
            prayerId = locked,
            rebuild = { rebuild() },
            openDatabase = { open },
            unlock = {
                open = null
                false
            },
            mayOpen = { false },
        )

        assertEquals(NotificationTapHandler.Answer.Offer(emptyList()), answer)
    }

    @Test
    fun `A taken tap gives the latest prayer once`() {
        val handler = NotificationTapHandler()
        handler.receiveTap(3)
        handler.receiveTap(4)

        assertEquals(4L, handler.takeTap(isImportOnScreen = false))

        handler.receiveTap()
        assertTrue(handler.state.value.hasPendingTap)
        assertNull(handler.takeTap(isImportOnScreen = false))
    }

    @Test
    fun `A tap that waits again keeps the prayer of a later tap`() {
        val handler = NotificationTapHandler()
        handler.receiveTap(3)
        handler.takeTap(isImportOnScreen = false)
        handler.receiveTap(4)

        handler.receiveTap()

        assertEquals(4L, handler.takeTap(isImportOnScreen = false))
    }

    @Test
    fun `A group tap forgets a waiting prayer, which a tap that waits again keeps`() {
        val handler = NotificationTapHandler()
        handler.receiveTap(3)
        handler.receiveTap()
        assertEquals(
            NotificationTapHandler.State(hasPendingTap = true, tappedPrayerId = 3),
            handler.state.value,
        )

        handler.receiveTapWithNoPrayer()

        assertEquals(NotificationTapHandler.State(hasPendingTap = true), handler.state.value)
        assertNull(handler.takeTap(isImportOnScreen = false))
    }

    @Test
    fun recentlyNotifiedPrayersOfAClosedDatabaseIsEmpty() = withRig {
        val closed = reopen()
        closed.close()
        assertEquals(emptyList<Any>(), NotificationTapHandler.recentlyNotifiedPrayers(closed))
    }
}
