package com.multithreadedllc.prayercards.prayerkit.reminders

import androidx.sqlite.execSQL
import com.multithreadedllc.prayercards.prayerkit.FakeReminderCenter
import com.multithreadedllc.prayercards.prayerkit.MapStore
import com.multithreadedllc.prayercards.prayerkit.contractDb
import com.multithreadedllc.prayercards.prayerkit.date
import com.multithreadedllc.prayercards.prayerkit.execute
import com.multithreadedllc.prayercards.prayerkit.instant
import com.multithreadedllc.prayercards.prayerkit.long
import com.multithreadedllc.prayercards.prayerkit.rows
import com.multithreadedllc.prayercards.prayerkit.zone
import com.multithreadedllc.prayercards.prayerkit.data.PrayerDatabase
import com.multithreadedllc.prayercards.prayerkit.data.PrayerFrequency
import com.multithreadedllc.prayercards.prayerkit.data.RecordDecodingError
import com.multithreadedllc.prayercards.prayerkit.data.ticks
import com.multithreadedllc.prayercards.prayerkit.preferences.AppPreferences
import com.multithreadedllc.prayercards.prayerkit.withContractCopy
import java.io.File
import java.io.IOException
import java.lang.reflect.Modifier
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val FRESH = "fresh-install.db"
private const val LONG_UPGRADED = "long-upgraded.db"
private const val NATIVE_WRITTEN = "native-written.db"
private const val MIGRATED = "NativeRemindersMigrated"
private const val SET_TICKS = "ReminderSetTicks"

private val noon = instant(date(2025, 3, 1, 12))

/** An unknown frequency, a missing title and an invalid date, each with the class of its decoding error. */
private val damages = listOf(
    "PrayerFrequency = 9" to "UnknownEnumValue",
    "Title = NULL" to "InvalidValue",
    "CreatedAt = 'Heal'" to "InvalidDate",
)

private fun daily(hour: Int = 9, minute: Int = 0) = ReminderRepeat(PrayerFrequency.Daily, hour, minute)

private fun weekly(weekday: Int) = ReminderRepeat(PrayerFrequency.Weekly, 9, 0, day = weekday)

private fun monthly(day: Int) = ReminderRepeat(PrayerFrequency.Monthly, 9, 0, day = day)

private fun yearly(month: Int, day: Int) = ReminderRepeat(PrayerFrequency.Yearly, 9, 0, day = day, month = month)

private fun request(
    prayerId: Long,
    fireAt: LocalDateTime,
    repeat: ReminderRepeat? = daily(fireAt.hour, fireAt.minute),
) = ReminderRequest(prayerId, instant(fireAt), repeat)

private class Rig(val file: File, val database: PrayerDatabase) {
    val store = MapStore()
    val preferences = AppPreferences(store)
    val center = FakeReminderCenter()
    val messages = mutableListOf<String>()

    fun scheduler(zoneId: ZoneId = zone) =
        ReminderScheduler(database, preferences, center, zoneId) { messages += it }

    fun reconcile(now: Instant = noon) = scheduler().reconcile(now)

    fun pendingRequests(now: Instant = noon) = scheduler().pendingRequests(now)

    fun execute(sql: String) = database.execute(sql)

    /** A notifying, unanswered prayer created on 2025-01-01, and its ID. */
    fun insertPrayer(
        cardId: Long = 1,
        frequency: PrayerFrequency = PrayerFrequency.Daily,
        hour: Int? = 9,
        minute: Int? = 0,
        dayOfMonth: Int? = null,
        notifyDate: LocalDateTime? = null,
        dayOfWeek: Int? = null,
    ): Long = database.read { connection ->
        connection.execSQL(
            """
            INSERT INTO PrayerRequest (PrayerCardId, Title, CanNotify, PrayerFrequency, NotifyHour,
                NotifyMinute, NotifyDayOfMonth, NotifyDate, IsAnswered, CreatedAt, UpdatedAt, NotifyDayOfWeek)
            VALUES ($cardId, 'Heal', 1, ${frequency.rawValue}, ${hour ?: "NULL"}, ${minute ?: "NULL"},
                ${dayOfMonth ?: "NULL"}, ${notifyDate?.ticks ?: "NULL"}, 0,
                ${date(2025, 1, 1).ticks}, ${date(2025, 1, 1).ticks}, ${dayOfWeek ?: "NULL"})
            """,
        )
        connection.long("SELECT last_insert_rowid()")
    }

    fun prayerRow(id: Long): List<String?> = rows("SELECT * FROM PrayerRequest WHERE Id = $id").single()

    fun insertPrayed(prayerId: Long, at: LocalDateTime) = execute(
        "INSERT INTO PrayerInteraction (PrayerId, InteractionType, InteractionAt, CreatedAt, UpdatedAt) " +
            "VALUES ($prayerId, 'Prayed', ${at.ticks}, ${at.ticks}, ${at.ticks})",
    )

    fun tagLink(tagId: Long, prayerId: Long) = execute(
        "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) " +
            "VALUES (0, $tagId, $prayerId, ${date(2025, 1, 1).ticks})",
    )

    /** The prayers linked to the tag, lowest ID first. */
    fun tagged(tagId: Long): List<Long> =
        rows("SELECT PrayerRequestId FROM PrayerCardTag WHERE PrayerTagId = $tagId ORDER BY PrayerRequestId")
            .map { it.single()!!.toLong() }

    fun rows(sql: String): List<List<String?>> = database.read { it.rows(sql) }
}

class ReminderSchedulerTests {
    private fun withCopy(file: String, body: Rig.() -> Unit) = withContractCopy(file) { copy ->
        PrayerDatabase(copy.path).use { Rig(copy, it).body() }
    }

    @Test
    fun `Pending identifiers include the added reminders`() = withCopy(FRESH) {
        val id = insertPrayer(frequency = PrayerFrequency.Monthly, dayOfMonth = 31)
        val now = instant(date(2026, 10, 28))
        val derived = pendingRequests(now)
        reconcile(now)
        assertEquals(listOf(request(id, date(2026, 10, 31, 9), monthly(31))), derived)
        assertEquals(derived, center.pending)
    }

    @Test
    fun `A rejected reminder is logged and the others are still scheduled`() = withCopy(FRESH) {
        val first = insertPrayer(hour = 13)
        val refused = insertPrayer(hour = 14)
        val last = insertPrayer(hour = 15)
        center.refusedIds += refused
        reconcile()
        assertEquals(listOf(first, last), center.pending.map { it.prayerId })
        assertEquals(listOf("Scheduling prayer $refused failed: IllegalStateException"), messages)
    }

    @Test
    fun `Notifications off leaves no reminder and no pending identifier`() = withCopy(FRESH) {
        insertPrayer()
        store.values["AllowNotifications"] = false
        center.pending += ReminderRequest(99, noon)
        reconcile()
        assertEquals(listOf("removeLegacyRequests", "removeAllPendingRequests"), center.calls)
        assertEquals(emptyList<ReminderRequest>(), center.pending)
        // A plan with notifications off reads nothing, so it needs no table.
        execute("DROP TABLE PrayerRequest")
        assertEquals(emptyList<ReminderRequest>(), pendingRequests())
    }

    @Test
    fun `Answered or silenced day 31 prayer gets nothing`() {
        for (setup in listOf("IsAnswered = 1", "CanNotify = 0")) {
            withCopy(FRESH) {
                insertPrayer(frequency = PrayerFrequency.Monthly, dayOfMonth = 31)
                execute("UPDATE PrayerRequest SET $setup")
                reconcile()
                assertEquals(setup, emptyList<ReminderRequest>(), center.pending)
                assertEquals(setup, emptyList<ReminderRequest>(), pendingRequests())
            }
        }
    }

    @Test
    fun reconcileOnLongUpgradedSchedulesMonthly7() = withCopy(LONG_UPGRADED) {
        reconcile()
        assertEquals(listOf(request(7, date(2025, 4, 1, 9), monthly(1))), center.pending)
    }

    @Test
    fun pendingIdentifiersMatchReconcileWithoutSideEffects() = withCopy(LONG_UPGRADED) {
        insertPrayer(hour = 20)
        insertPrayer(hour = 13)
        val before = file.readBytes()
        val derived = pendingRequests()
        assertEquals(emptyList<String>(), center.calls)
        assertEquals(emptyList<String>(), store.writtenKeys)
        assertArrayEquals(before, file.readBytes())

        reconcile()
        assertEquals(derived, center.pending)
        assertEquals(3, derived.size)
    }

    @Test
    fun reconcileTwiceYieldsIdenticalPendingSet() = withCopy(LONG_UPGRADED) {
        reconcile()
        val first = center.pending.toList()
        reconcile()
        assertEquals(first, center.pending)
        assertEquals(1, first.size)
    }

    @Test
    fun reconcileWipesLegacyPendingFirst() = withCopy(LONG_UPGRADED) {
        center.legacy += "legacy"
        reconcile()
        assertEquals(emptySet<String>(), center.legacy)
        assertEquals(
            listOf("removeLegacyRequests", "removeAllPendingRequests", "add 7"),
            center.calls,
        )
    }

    @Test
    fun firstLaunchWipeRunsWhenNotificationsDisallowed() = withCopy(LONG_UPGRADED) {
        store.values["AllowNotifications"] = false
        center.legacy += "legacy"
        reconcile()
        assertEquals(emptySet<String>(), center.legacy)
        assertEquals(emptyList<ReminderRequest>(), center.pending)
        assertTrue(preferences.nativeRemindersMigrated)
    }

    @Test
    fun oneFailureDoesNotStopOthers() = withCopy(FRESH) {
        val first = insertPrayer()
        val second = insertPrayer()
        center.refusedIds += first
        reconcile()
        assertEquals(listOf(second), center.pending.map { it.prayerId })
    }

    @Test
    fun missingTimeUsesPreferenceDefault() = withCopy(FRESH) {
        store.values["DefaultNotifyHour"] = 6
        store.values["DefaultNotifyMinute"] = 45
        val neither = insertPrayer(hour = null, minute = null)
        val noHour = insertPrayer(hour = null, minute = 15)
        val noMinute = insertPrayer(hour = 20, minute = null)
        reconcile()
        assertEquals(
            listOf(
                request(noMinute, date(2025, 3, 1, 20, 45)),
                request(noHour, date(2025, 3, 2, 6, 15)),
                request(neither, date(2025, 3, 2, 6, 45)),
            ),
            center.pending,
        )
    }

    @Test
    fun requestsAreAddedSoonestFirstThenByPrayerId() = withCopy(FRESH) {
        val later = insertPrayer(hour = 15)
        val soon = insertPrayer(hour = 13)
        val alsoSoon = insertPrayer(hour = 13)
        execute("UPDATE PrayerRequest SET Id = 100 WHERE Id = $soon")
        reconcile()
        assertEquals(
            listOf("add $alsoSoon", "add 100", "add $later"),
            center.calls.filter { it.startsWith("add") },
        )
    }

    @Test
    fun aPassedOneTimeReminderGetsNoRequest() = withCopy(FRESH) {
        insertPrayer(frequency = PrayerFrequency.OneTime, notifyDate = date(2025, 2, 1))
        val ahead = insertPrayer(frequency = PrayerFrequency.OneTime, notifyDate = date(2025, 4, 1))
        reconcile()
        assertEquals(listOf(request(ahead, date(2025, 4, 1, 9), repeat = null)), center.pending)
    }

    @Test
    fun aLockedOrHiddenCardGetsItsRequest() {
        for (mode in listOf(1, 2)) {
            withCopy(FRESH) {
                val id = insertPrayer()
                execute("UPDATE PrayerCard SET ProtectionMode = $mode WHERE Id = 1")
                reconcile()
                assertEquals("mode $mode", listOf(id), center.pending.map { it.prayerId })
            }
        }
    }

    @Test
    fun anArchivedCardGetsNoRequestUntilItIsUnarchived() = withCopy(LONG_UPGRADED) {
        store.values["ArchivedFolderId"] = 2
        val elsewhere = insertPrayer(cardId = 1)
        val settings = prayerRow(7)

        execute("UPDATE PrayerCard SET BoxId = 2 WHERE Id = 3")
        reconcile()
        assertEquals(listOf(elsewhere), center.pending.map { it.prayerId })
        assertEquals(center.pending, pendingRequests())
        assertEquals(settings, prayerRow(7))

        execute("UPDATE PrayerCard SET BoxId = 1 WHERE Id = 3")
        reconcile()
        assertEquals(listOf(elsewhere, 7L), center.pending.map { it.prayerId })
        assertEquals(settings, prayerRow(7))
    }

    @Test
    fun withNoArchivedCollectionACardInBoxZeroIsPlanned() = withCopy(FRESH) {
        val id = insertPrayer()
        execute("UPDATE PrayerCard SET BoxId = 0")
        assertEquals(listOf(id), pendingRequests().map { it.prayerId })
    }

    @Test
    fun aPrayerWhoseCardRowIsMissingGetsItsRequest() = withCopy(FRESH) {
        store.values["ArchivedFolderId"] = 2
        val id = insertPrayer(cardId = 99)
        reconcile()
        assertEquals(listOf(id), center.pending.map { it.prayerId })
    }

    @Test
    fun noPrayerToPlanRemovesThePendingRequestsAndAddsNone() = withCopy(FRESH) {
        center.pending += ReminderRequest(99, noon)
        reconcile()
        assertEquals(listOf("removeLegacyRequests", "removeAllPendingRequests"), center.calls)
        assertEquals(emptyList<ReminderRequest>(), center.pending)
        assertEquals(emptyList<ReminderRequest>(), pendingRequests())
    }

    @Test
    fun moreThan64RemindersAllGetARequest() = withCopy(FRESH) {
        val ids = List(70) { insertPrayer() }
        reconcile()
        assertEquals(ids, center.pending.map { it.prayerId })
    }

    @Test
    fun theLegacyCleanupIsSkippedOnceTheFlagIsSet() = withCopy(LONG_UPGRADED) {
        store.values[MIGRATED] = true
        reconcile()
        assertEquals(listOf("removeAllPendingRequests", "add 7"), center.calls)
        assertEquals(listOf(SET_TICKS), store.writtenKeys)
    }

    @Test
    fun theFlagIsSetOnlyAfterTheLegacyCleanupReturns() = withCopy(FRESH) {
        var flagDuringCleanup: Boolean? = null
        center.duringRemoveLegacy = { flagDuringCleanup = preferences.nativeRemindersMigrated }
        reconcile()
        assertEquals(false, flagDuringCleanup)
        assertTrue(preferences.nativeRemindersMigrated)
    }

    @Test
    fun aFailedLegacyCleanupIsLoggedAndRunsAgain() = withCopy(LONG_UPGRADED) {
        center.legacyFailure = IOException("Heal is still pending")
        reconcile()
        assertEquals(false, preferences.nativeRemindersMigrated)
        assertEquals(listOf(7L), center.pending.map { it.prayerId })
        assertEquals(listOf("Clearing the 1.7.2 reminders failed: IOException"), messages)

        center.legacyFailure = null
        center.calls.clear()
        reconcile()
        assertEquals("removeLegacyRequests", center.calls.first())
        assertTrue(preferences.nativeRemindersMigrated)
    }

    @Test
    fun aPrayerWhoseFireTimeCannotBeComputedIsLoggedAndTheOthersArePlanned() = withCopy(FRESH) {
        // At noon on the last day java.time holds, 09:00 has no next day and 13:00 is still ahead.
        val last = LocalDateTime.of(LocalDate.MAX, date(2025, 1, 1, 12).toLocalTime())
        val failing = insertPrayer(hour = 9)
        val planned = insertPrayer(hour = 13)
        scheduler(ZoneOffset.UTC).reconcile(last.toInstant(ZoneOffset.UTC))
        assertEquals(listOf(planned), center.pending.map { it.prayerId })
        assertEquals(listOf("Scheduling prayer $failing failed: DateTimeException"), messages)
    }

    @Test
    fun aDamagedPrayerIsSkippedAndEveryOtherPrayerIsScheduledAndTagged() {
        for ((damage, error) in damages) {
            withCopy(FRESH) {
                val first = insertPrayer(hour = 8)
                val damaged = insertPrayer(hour = 9)
                val last = insertPrayer(hour = 10)
                execute("UPDATE PrayerRequest SET Details = 'Heal my sister', $damage WHERE Id = $damaged")
                val row = prayerRow(damaged)
                tagLink(tagId = 1, prayerId = damaged)

                reconcile()

                assertEquals(
                    damage,
                    listOf(request(first, date(2025, 3, 2, 8)), request(last, date(2025, 3, 2, 10))),
                    center.pending,
                )
                assertEquals(damage, listOf(first, last), tagged(1))
                assertEquals(damage, row, prayerRow(damaged))
                assertEquals(damage, listOf("Reading prayer $damaged failed: $error"), messages)

                messages.clear()
                assertEquals(damage, center.pending, pendingRequests())
                assertEquals(damage, listOf("Reading prayer $damaged failed: $error"), messages)
            }
        }
    }

    @Test
    fun withOnlyDamagedPrayersEachIsSkippedAndNoAlarmIsLeftPending() = withCopy(FRESH) {
        val ids = damages.map { (damage, _) ->
            insertPrayer().also { execute("UPDATE PrayerRequest SET $damage WHERE Id = $it") }
        }
        center.pending += ReminderRequest(99, noon)
        tagLink(tagId = 1, prayerId = ids.first())

        reconcile()

        assertEquals(emptyList<ReminderRequest>(), center.pending)
        assertEquals(emptyList<Long>(), tagged(1))
        assertEquals(ids.zip(damages) { id, (_, error) -> "Reading prayer $id failed: $error" }, messages)
        assertEquals(emptyList<ReminderRequest>(), pendingRequests())
    }

    @Test
    fun aFailedDatabaseReadThrowsBeforeAnyNativeRequestChanges() = withCopy(LONG_UPGRADED) {
        store.values[MIGRATED] = true
        store.values["ArchivedFolderId"] = 2
        center.pending += ReminderRequest(99, noon)
        execute("ALTER TABLE PrayerCard RENAME COLUMN BoxId TO Renamed")
        assertThrows(RuntimeException::class.java) { reconcile() }
        assertThrows(RuntimeException::class.java) { pendingRequests() }
        assertEquals(emptyList<String>(), center.calls)
        assertEquals(listOf(ReminderRequest(99, noon)), center.pending)
    }

    // A missing column reads as a decoding error on every row, so skipping those rows would remove every alarm.
    @Test
    fun aMissingPrayerColumnThrowsBeforeAnyNativeRequestChanges() {
        var columns = emptyList<String>()
        withCopy(LONG_UPGRADED) {
            columns = rows("SELECT name FROM pragma_table_info('PrayerRequest')").map { it.single()!! }
        }
        // NotifyDate may be absent, which `aDatabaseWithoutNotifyDateStillPlansItsReminders` covers.
        for (column in columns - "NotifyDate") {
            withCopy(LONG_UPGRADED) {
                center.pending += ReminderRequest(99, noon)
                execute("ALTER TABLE PrayerRequest RENAME COLUMN $column TO Renamed")
                assertThrows(column, Exception::class.java) { reconcile() }
                assertThrows(column, Exception::class.java) { pendingRequests() }
                assertEquals(column, emptyList<String>(), center.calls)
                assertEquals(column, listOf(ReminderRequest(99, noon)), center.pending)
            }
        }
    }

    // 1.6.0 to 1.6.2 made no NotifyDate column.
    @Test
    fun aDatabaseWithoutNotifyDateStillPlansItsReminders() = withCopy(LONG_UPGRADED) {
        execute("ALTER TABLE PrayerRequest DROP COLUMN NotifyDate")
        reconcile()
        assertEquals(listOf(request(7, date(2025, 4, 1, 9), monthly(1))), center.pending)
    }

    @Test
    fun anUnreadableAnsweredOrSilencedPrayerDoesNotStopTheOthers() {
        for (setup in listOf("IsAnswered = 1", "CanNotify = 0")) {
            withCopy(FRESH) {
                val unreadable = insertPrayer()
                val other = insertPrayer()
                execute("UPDATE PrayerRequest SET $setup, PrayerFrequency = 9 WHERE Id = $unreadable")
                reconcile()
                assertEquals(setup, listOf(other), center.pending.map { it.prayerId })
            }
        }
    }

    @Test
    fun aFailedFirstReadLeavesTheLegacyRemindersForTheNextRebuild() {
        for (allowNotifications in listOf(true, false)) {
            withCopy(LONG_UPGRADED) {
                store.values["AllowNotifications"] = allowNotifications
                center.legacy += "legacy"
                execute("ALTER TABLE PrayerRequest RENAME COLUMN Title TO Renamed")
                assertThrows(RecordDecodingError::class.java) { reconcile() }
                assertEquals(
                    if (allowNotifications) emptyList() else listOf("removeLegacyRequests", "removeAllPendingRequests"),
                    center.calls,
                )
                assertEquals(if (allowNotifications) setOf("legacy") else emptySet(), center.legacy)
                assertEquals(!allowNotifications, preferences.nativeRemindersMigrated)
            }
        }
    }

    @Test
    fun withNotificationsOffAFailedReadLeavesNoAlarmPending() {
        // The read of the prayers fails on the first, the read of the archived cards on the second.
        for (column in listOf("PrayerRequest RENAME COLUMN Title", "PrayerCard RENAME COLUMN BoxId")) {
            for (migrated in listOf(false, true)) {
                withCopy(LONG_UPGRADED) {
                    val case = "$column, migrated $migrated"
                    store.values["AllowNotifications"] = false
                    store.values["ArchivedFolderId"] = 2
                    store.values[MIGRATED] = migrated
                    if (!migrated) center.legacy += "legacy"
                    center.pending += ReminderRequest(99, noon)
                    tagLink(tagId = 6, prayerId = 5)
                    val links = rows("SELECT * FROM PrayerCardTag ORDER BY Id")
                    execute("ALTER TABLE $column TO Renamed")

                    assertThrows(case, Exception::class.java) { reconcile() }

                    assertEquals(case, emptyList<ReminderRequest>(), center.pending)
                    assertEquals(case, emptySet<String>(), center.legacy)
                    assertEquals(
                        case,
                        listOfNotNull("removeLegacyRequests".takeUnless { migrated }, "removeAllPendingRequests"),
                        center.calls,
                    )
                    assertEquals(case, links, rows("SELECT * FROM PrayerCardTag ORDER BY Id"))
                }
            }
        }
    }

    @Test
    fun withNotificationsOffARebuildWithNothingPendingAndNoNotifyingPrayerAddsNothing() = withCopy(FRESH) {
        store.values["AllowNotifications"] = false
        reconcile()
        assertEquals(listOf("removeLegacyRequests", "removeAllPendingRequests"), center.calls)
        assertEquals(emptyList<ReminderRequest>(), center.pending)
    }

    @Test
    fun withNotificationsOffAFailedRecomputeLeavesNoAlarmPending() = withCopy(LONG_UPGRADED) {
        store.values["AllowNotifications"] = false
        center.legacy += "legacy"
        center.pending += ReminderRequest(99, noon)
        execute(
            "CREATE TRIGGER RefuseLink BEFORE INSERT ON PrayerCardTag BEGIN SELECT RAISE(ABORT, 'Heal'); END",
        )
        reconcile()
        assertEquals(emptySet<String>(), center.legacy)
        assertEquals(emptyList<ReminderRequest>(), center.pending)
        assertEquals(listOf("Recently Notified recompute failed: SQLiteException"), messages)
    }

    @Test
    fun reconcileWritesTheSetTimesTheMigratedFlagTheTagLinksAndNothingElse() {
        val tables = listOf(
            "PrayerCard", "PrayerRequest", "PrayerTag", "PrayerInteraction", "UserColor", "CardBox",
        )
        // Only a fixture with a reminder on has a set time to keep.
        val files = listOf(
            FRESH to listOf(MIGRATED),
            LONG_UPGRADED to listOf(SET_TICKS, MIGRATED),
            NATIVE_WRITTEN to listOf(SET_TICKS, MIGRATED),
        )
        for ((file, keys) in files) {
            withCopy(file) {
                val before = tables.map { rows("SELECT * FROM $it ORDER BY Id") }
                reconcile()
                reconcile()
                assertEquals(file, keys, store.writtenKeys)
                assertEquals(file, before, tables.map { rows("SELECT * FROM $it ORDER BY Id") })
            }
        }
    }

    @Test
    fun reconcileLeavesOnlyPrayer7OnTheRecentlyNotifiedTag() {
        for (allowNotifications in listOf(true, false)) {
            withCopy(LONG_UPGRADED) {
                store.values["AllowNotifications"] = allowNotifications
                tagLink(tagId = 6, prayerId = 5)
                val others = rows("SELECT * FROM PrayerCardTag WHERE PrayerTagId != 6 ORDER BY Id")

                reconcile()

                assertEquals(
                    listOf(listOf("0", "7", "${date(2025, 3, 1, 12).ticks}")),
                    rows("SELECT PrayerCardId, PrayerRequestId, CreatedAt FROM PrayerCardTag WHERE PrayerTagId = 6"),
                )
                assertEquals(others, rows("SELECT * FROM PrayerCardTag WHERE PrayerTagId != 6 ORDER BY Id"))
            }
        }
    }

    @Test
    fun disallowedStillRecomputesTag() = withCopy(LONG_UPGRADED) {
        store.values["AllowNotifications"] = false
        reconcile()
        assertEquals(listOf(7L), tagged(6))
    }

    @Test
    fun recentlyNotifiedOutsideWindowClears() = withCopy(LONG_UPGRADED) {
        reconcile()
        assertEquals(listOf(7L), tagged(6))
        reconcile(instant(date(2025, 3, 5, 12)))
        assertEquals(emptyList<Long>(), tagged(6))
    }

    @Test
    fun `A prayer prayed since its reminder fired is not tagged again`() = withCopy(FRESH) {
        val prayedAfter = insertPrayer()
        val prayedBefore = insertPrayer()
        insertPrayed(prayedAfter, date(2025, 3, 1, 10))
        insertPrayed(prayedBefore, date(2025, 3, 1, 8))

        reconcile()
        assertEquals(listOf(prayedBefore), tagged(1))

        reconcile(instant(date(2025, 3, 2, 12)))
        assertEquals(listOf(prayedAfter, prayedBefore), tagged(1))
    }

    @Test
    fun aPrayerPrayedAtItsReminderIsNotTagged() = withCopy(FRESH) {
        val id = insertPrayer()
        insertPrayed(id, date(2025, 2, 1, 9))
        insertPrayed(id, date(2025, 3, 1, 9))
        reconcile()
        assertEquals(emptyList<Long>(), tagged(1))
    }

    @Test
    fun noNotifyingPrayersLeavesNothing() = withCopy(FRESH) {
        tagLink(tagId = 1, prayerId = 99)
        reconcile()
        assertEquals(emptyList<ReminderRequest>(), center.pending)
        assertEquals(emptyList<Long>(), tagged(1))
    }

    @Test
    fun withNoRecentlyNotifiedTagNothingIsWritten() = withCopy(LONG_UPGRADED) {
        execute("DELETE FROM PrayerTag WHERE Id = 6")
        val before = file.readBytes()
        reconcile()
        assertArrayEquals(before, file.readBytes())
        assertEquals(listOf(7L), center.pending.map { it.prayerId })
        assertEquals(emptyList<String>(), messages)
    }

    @Test
    fun theRecentlyNotifiedTagIsFoundWithoutCase() = withCopy(LONG_UPGRADED) {
        execute("UPDATE PrayerTag SET Name = 'recently NOTIFIED' WHERE Id = 6")
        reconcile()
        assertEquals(listOf(7L), tagged(6))
    }

    @Test
    fun anArchivedCardsPrayerIsNeverTagged() = withCopy(LONG_UPGRADED) {
        store.values["ArchivedFolderId"] = 2
        tagLink(tagId = 6, prayerId = 7)
        execute("UPDATE PrayerCard SET BoxId = 2 WHERE Id = 3")
        reconcile()
        assertEquals(emptyList<Long>(), tagged(6))
    }

    @Test
    fun aFailedRecomputeKeepsTheLinksAndStillSetsTheAlarms() = withCopy(LONG_UPGRADED) {
        tagLink(tagId = 6, prayerId = 5)
        // Fails after the delete, so the links stay only if both run in one transaction.
        execute(
            "CREATE TRIGGER RefuseLink BEFORE INSERT ON PrayerCardTag BEGIN SELECT RAISE(ABORT, 'Heal'); END",
        )
        reconcile()
        assertEquals(listOf(5L), tagged(6))
        assertEquals(listOf(7L), center.pending.map { it.prayerId })
        assertEquals(listOf("Recently Notified recompute failed: SQLiteException"), messages)
    }

    /** As an alarm set earlier that was not posted leaves it. */
    private fun Rig.setAlarm(prayerId: Long, fireAt: LocalDateTime, repeat: ReminderRepeat? = null) {
        center.pending += request(prayerId, fireAt, repeat)
    }

    @Test
    fun `A due reminder is posted before its next alarm replaces it`() = withCopy(FRESH) {
        store.values[MIGRATED] = true
        val id = insertPrayer()
        setAlarm(id, date(2025, 3, 1, 9))
        reconcile()
        assertEquals(listOf(id to "Heal"), center.posted)
        assertEquals(listOf("post $id", "removeAllPendingRequests", "add $id"), center.calls)
        assertEquals(listOf(request(id, date(2025, 3, 2, 9))), center.pending)
    }

    @Test
    fun `An alarm is due from its fire time through the 24th hour after it`() {
        val cases = listOf(
            noon.plusMillis(1) to false,
            noon to true,
            noon.minusSeconds(24 * 60 * 60) to true,
            noon.minusSeconds(24 * 60 * 60).minusMillis(1) to false,
        )
        for ((fireAt, isDue) in cases) {
            withCopy(FRESH) {
                val id = insertPrayer(hour = 13)
                center.pending += ReminderRequest(id, fireAt)
                reconcile()
                assertEquals("$fireAt", if (isDue) listOf(id to "Heal") else emptyList(), center.posted)
                assertEquals("$fireAt", listOf(request(id, date(2025, 3, 1, 13))), center.pending)
            }
        }
    }

    @Test
    fun `A reminder missed while the phone was off is posted by the first rebuild and only once`() =
        withCopy(FRESH) {
            val id = insertPrayer()
            reconcile(instant(date(2025, 2, 28, 12)))
            reconcile()
            reconcile()
            reconcile(noon.plusSeconds(60))
            assertEquals(listOf(id to "Heal"), center.posted)
        }

    @Test
    fun `Reminders due at the same minute each post once`() = withCopy(FRESH) {
        val ids = List(3) { insertPrayer() }
        ids.forEach { setAlarm(it, date(2025, 3, 1, 9)) }
        reconcile()
        reconcile()
        assertEquals(ids.map { it to "Heal" }, center.posted)
    }

    @Test
    fun `A one-time reminder posts once and sets no next alarm`() = withCopy(FRESH) {
        val id = insertPrayer(frequency = PrayerFrequency.OneTime, notifyDate = date(2025, 3, 1))
        setAlarm(id, date(2025, 3, 1, 9))
        reconcile()
        reconcile()
        assertEquals(listOf(id to "Heal"), center.posted)
        assertEquals(emptyList<ReminderRequest>(), center.pending)
    }

    @Test
    fun `A monthly reminder on day 31 is set for the last day of a shorter month after it posts`() =
        withCopy(FRESH) {
            val id = insertPrayer(frequency = PrayerFrequency.Monthly, dayOfMonth = 31)
            setAlarm(id, date(2025, 3, 31, 9))
            reconcile(instant(date(2025, 3, 31, 9, 1)))
            assertEquals(listOf(id to "Heal"), center.posted)
            assertEquals(listOf(request(id, date(2025, 4, 30, 9), monthly(31))), center.pending)
        }

    @Test
    fun `A posted daily, weekly, monthly or yearly reminder gets the next fire time`() {
        val cases = listOf(
            Triple(PrayerFrequency.Daily, date(2025, 3, 2, 9), daily()),
            // Created on Wednesday 2025-01-01, so it stays on Wednesdays.
            Triple(PrayerFrequency.Weekly, date(2025, 3, 5, 9), weekly(3)),
            Triple(PrayerFrequency.Monthly, date(2025, 4, 1, 9), monthly(1)),
            Triple(PrayerFrequency.Yearly, date(2026, 1, 1, 9), yearly(1, 1)),
        )
        for ((frequency, next, repeat) in cases) {
            withCopy(FRESH) {
                val id = insertPrayer(frequency = frequency)
                setAlarm(id, date(2025, 3, 1, 9))
                reconcile()
                assertEquals("$frequency", listOf(id to "Heal"), center.posted)
                assertEquals("$frequency", listOf(request(id, next, repeat)), center.pending)
            }
        }
    }

    @Test
    fun `Notifications off posts nothing and turning them on posts nothing that came due`() = withCopy(FRESH) {
        store.values["AllowNotifications"] = false
        val id = insertPrayer()
        setAlarm(id, date(2025, 3, 1, 9))
        reconcile()
        assertEquals(emptyList<ReminderRequest>(), center.pending)

        store.values["AllowNotifications"] = true
        reconcile()
        assertEquals(emptyList<Pair<Long, String>>(), center.posted)
        assertEquals(listOf(request(id, date(2025, 3, 2, 9))), center.pending)
    }

    @Test
    fun `A gone, answered or silenced prayer posts nothing and the others keep their alarms`() {
        for (setup in listOf("DELETE FROM PrayerRequest", "UPDATE PrayerRequest SET IsAnswered = 1",
            "UPDATE PrayerRequest SET CanNotify = 0")) {
            withCopy(FRESH) {
                val without = insertPrayer()
                val other = insertPrayer(hour = 13)
                setAlarm(without, date(2025, 3, 1, 9))
                execute("$setup WHERE Id = $without")
                reconcile()
                assertEquals(setup, emptyList<Pair<Long, String>>(), center.posted)
                assertEquals(setup, listOf(request(other, date(2025, 3, 1, 13))), center.pending)
            }
        }
    }

    @Test
    fun `A card protected after its alarm was set posts the generic text and no title`() {
        val protections = listOf(
            "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1",
            "UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 1",
            "UPDATE CardBox SET ProtectAllCards = 1, CardProtectionMode = 1 WHERE Id = 1",
        )
        for (protection in protections) {
            withCopy(FRESH) {
                val id = insertPrayer()
                reconcile(instant(date(2025, 2, 28, 12)))
                execute(protection)
                reconcile()
                assertEquals(protection, listOf(id to "Time to pray"), center.posted)
                assertEquals(protection, emptyList<String>(), messages.filter { "Heal" in it })
            }
        }
    }

    @Test
    fun `A notification that cannot be posted is logged and the rest goes on`() = withCopy(FRESH) {
        val refused = insertPrayer()
        val other = insertPrayer()
        listOf(refused, other).forEach { setAlarm(it, date(2025, 3, 1, 9)) }
        center.unpostableIds += refused
        reconcile()
        assertEquals(listOf(other to "Heal"), center.posted)
        assertEquals(listOf("Posting prayer $refused failed: IllegalStateException"), messages)
        assertEquals(listOf(refused, other), center.pending.map { it.prayerId })
    }

    @Test
    fun `A due reminder whose text cannot be read posts nothing and changes no alarm`() =
        withCopy(LONG_UPGRADED) {
            store.values[MIGRATED] = true
            setAlarm(7, date(2025, 3, 1, 9))
            // The plan reads no collection, so only the due reminder's text fails.
            execute("ALTER TABLE CardBox RENAME TO Renamed")
            assertThrows(Exception::class.java) { reconcile() }
            assertEquals(emptyList<String>(), center.calls)
            assertEquals(listOf(request(7, date(2025, 3, 1, 9), repeat = null)), center.pending)
        }

    @Test
    fun `A damaged due prayer posts nothing and the others are still posted`() {
        for ((damage, error) in damages) {
            withCopy(FRESH) {
                val damaged = insertPrayer()
                val other = insertPrayer()
                listOf(damaged, other).forEach { setAlarm(it, date(2025, 3, 1, 9)) }
                execute("UPDATE PrayerRequest SET $damage WHERE Id = $damaged")

                reconcile()

                assertEquals(damage, listOf(other to "Heal"), center.posted)
                assertEquals(damage, listOf(request(other, date(2025, 3, 2, 9))), center.pending)
                // Once for the plan and once for the due reminder.
                assertEquals(damage, List(2) { "Reading prayer $damaged failed: $error" }, messages)
            }
        }
    }

    @Test
    fun `A due reminder of a damaged card posts no title and the alarms are still set`() =
        withCopy(LONG_UPGRADED) {
            setAlarm(7, date(2025, 3, 1, 9))
            execute("UPDATE PrayerCard SET ProtectionMode = 9 WHERE Id = 3")

            reconcile()

            assertEquals(emptyList<Pair<Long, String>>(), center.posted)
            assertEquals(listOf(request(7, date(2025, 4, 1, 9), monthly(1))), center.pending)
            assertEquals(listOf("Reading prayer 7 failed: UnknownEnumValue"), messages)
        }

    private fun bodyAfter(setup: String): String? {
        var body: String? = null
        withCopy(FRESH) {
            val id = insertPrayer()
            execute(setup)
            body = scheduler().notificationBody(id)
        }
        return body
    }

    @Test
    fun `Every reminder of a protected card has the generic body`() = withCopy(FRESH) {
        val ids = List(3) { insertPrayer() }
        execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1")
        reconcile()
        assertEquals(
            List(3) { ReminderScheduler.protectedBody },
            center.pending.map { scheduler().notificationBody(it.prayerId) },
        )
        assertEquals(ids, center.pending.map { it.prayerId })
    }

    @Test
    fun lockedCardUsesGenericBody() =
        assertEquals("Time to pray", bodyAfter("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1"))

    @Test
    fun hiddenCardUsesGenericBody() =
        assertEquals("Time to pray", bodyAfter("UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 1"))

    @Test
    fun unprotectedCardInProtectAllBoxUsesGenericBody() {
        for (mode in listOf(1, 2)) {
            val body = bodyAfter("UPDATE CardBox SET ProtectAllCards = 1, CardProtectionMode = $mode WHERE Id = 1")
            assertEquals("mode $mode", "Time to pray", body)
        }
    }

    @Test
    fun unprotectedCardKeepsTitleBody() = withCopy(FRESH) {
        val id = insertPrayer()
        assertEquals("Heal", scheduler().notificationBody(id))
    }

    @Test
    fun aCardProtectedAfterItsAlarmWasSetGivesTheGenericBody() = withCopy(FRESH) {
        val id = insertPrayer()
        val scheduler = scheduler()
        scheduler.reconcile(noon)
        assertEquals("Heal", scheduler.notificationBody(id))
        execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1")
        assertEquals("Time to pray", scheduler.notificationBody(id))
    }

    @Test
    fun noReminderTextForAMissingAnsweredSilencedOrArchivedPrayer() = withCopy(LONG_UPGRADED) {
        store.values["ArchivedFolderId"] = 2
        assertNull(scheduler().notificationBody(999))
        for (setup in listOf("IsAnswered = 1", "CanNotify = 0", "CanNotify = NULL")) {
            execute("UPDATE PrayerRequest SET IsAnswered = 0, CanNotify = 1 WHERE Id = 7")
            execute("UPDATE PrayerRequest SET $setup WHERE Id = 7")
            assertNull(setup, scheduler().notificationBody(7))
        }
        execute("UPDATE PrayerRequest SET IsAnswered = 0, CanNotify = 1 WHERE Id = 7")
        assertEquals("Fixture Prayer 3", scheduler().notificationBody(7))
        execute("UPDATE PrayerCard SET BoxId = 2 WHERE Id = 3")
        assertNull(scheduler().notificationBody(7))
    }

    @Test
    fun aPrayerWhoseCardRowIsMissingKeepsItsTitle() = withCopy(FRESH) {
        val id = insertPrayer(cardId = 99)
        assertEquals("Heal", scheduler().notificationBody(id))
    }

    @Test
    fun aDatabaseWithoutNotifyDateStillGivesTheReminderText() = withCopy(LONG_UPGRADED) {
        execute("ALTER TABLE PrayerRequest DROP COLUMN NotifyDate")
        assertEquals("Fixture Prayer 3", scheduler().notificationBody(7))
    }

    @Test
    fun aFailedReadThrowsInsteadOfGivingATitle() {
        val damage = damages.map { (damage, _) -> "UPDATE PrayerRequest SET $damage WHERE Id = 7" } + listOf(
            "UPDATE PrayerCard SET ProtectionMode = 9 WHERE Id = 3",
            "ALTER TABLE CardBox RENAME TO Renamed",
        )
        for (sql in damage) {
            withCopy(LONG_UPGRADED) {
                execute(sql)
                val scheduler = scheduler()
                assertThrows(sql, Exception::class.java) { scheduler.notificationBody(7) }
            }
        }
    }

    @Test
    fun aRequestHoldsThePrayerIdFireTimeAndScheduleNumbersOnly() {
        fun fields(type: Class<*>) = type.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
        val request = fields(ReminderRequest::class.java)
        val repeat = fields(ReminderRepeat::class.java)

        assertEquals(setOf("prayerId", "fireAt", "repeat"), request.map { it.name }.toSet())
        assertEquals(setOf("frequency", "hour", "minute", "day", "month"), repeat.map { it.name }.toSet())
        assertEquals(emptyList<String>(), (request + repeat).filter { it.type == String::class.java }.map { it.name })
    }

    @Test
    fun aRebuildRecordsEachScheduleWithItsResolvedDay() = withCopy(FRESH) {
        // Created on Wednesday 2025-01-01, which stands in for a day that is not stored or out of range.
        val cases = listOf(
            insertPrayer(frequency = PrayerFrequency.Daily) to daily(),
            insertPrayer(frequency = PrayerFrequency.Weekly) to weekly(3),
            insertPrayer(frequency = PrayerFrequency.Weekly, dayOfWeek = 9) to weekly(3),
            insertPrayer(frequency = PrayerFrequency.Weekly, dayOfWeek = 0) to weekly(0),
            insertPrayer(frequency = PrayerFrequency.Monthly) to monthly(1),
            insertPrayer(frequency = PrayerFrequency.Monthly, dayOfMonth = 40) to monthly(31),
            insertPrayer(frequency = PrayerFrequency.Yearly) to yearly(1, 1),
            insertPrayer(frequency = PrayerFrequency.Yearly, notifyDate = date(2024, 2, 29)) to yearly(2, 29),
            insertPrayer(frequency = PrayerFrequency.OneTime, notifyDate = date(2025, 4, 1)) to null,
        )

        reconcile()

        assertEquals(cases.toMap(), center.pending.associate { it.prayerId to it.repeat })
    }

    private fun Rig.postWithoutDatabase(prayerId: Long, now: Instant = noon) =
        ReminderScheduler.postWithoutDatabase(center, preferences, prayerId, now, zone) { messages += it }

    /** A rig over no readable database, with one alarm recorded for prayer 7. */
    private fun withRecordedAlarm(
        fireAt: Instant,
        repeat: ReminderRepeat? = null,
        body: Rig.() -> Unit,
    ) = withCopy(FRESH) {
        execute("DROP TABLE PrayerRequest")
        center.pending += ReminderRequest(7, fireAt, repeat)
        body()
    }

    @Test
    fun `Without a database each repeating reminder posts and sets its next alarm`() {
        data class Case(val repeat: ReminderRepeat, val due: LocalDateTime, val next: LocalDateTime)
        val cases = listOf(
            Case(daily(), date(2025, 3, 1, 9), date(2025, 3, 2, 9)),
            // 2025-03-01 is a Saturday.
            Case(weekly(6), date(2025, 3, 1, 9), date(2025, 3, 8, 9)),
            Case(weekly(0), date(2025, 3, 2, 9), date(2025, 3, 9, 9)),
            Case(monthly(31), date(2025, 3, 31, 9), date(2025, 4, 30, 9)),
            Case(monthly(31), date(2025, 1, 31, 9), date(2025, 2, 28, 9)),
            Case(yearly(3, 1), date(2025, 3, 1, 9), date(2026, 3, 1, 9)),
            Case(yearly(2, 29), date(2024, 2, 29, 9), date(2025, 2, 28, 9)),
            Case(yearly(2, 29), date(2027, 2, 28, 9), date(2028, 2, 29, 9)),
        )
        for ((repeat, due, next) in cases) {
            withRecordedAlarm(instant(due), repeat) {
                postWithoutDatabase(7, instant(due).plusSeconds(60))

                val case = "$repeat due $due"
                assertEquals(case, listOf(7L to "Time to pray"), center.posted)
                assertEquals(case, listOf(request(7, next, repeat)), center.pending)
                assertEquals(case, emptyList<String>(), messages)
            }
        }
    }

    @Test
    fun `Without a database a repeating alarm delivered again for its due time posts nothing more`() =
        withRecordedAlarm(noon, daily()) {
            postWithoutDatabase(7)
            postWithoutDatabase(7)

            assertEquals(listOf(7L to "Time to pray"), center.posted)
            assertEquals(listOf("post 7", "add 7"), center.calls)
        }

    @Test
    fun `Without a database a repeating alarm over 24 hours late posts nothing and sets the next`() =
        withRecordedAlarm(instant(date(2025, 2, 27, 9)), daily()) {
            postWithoutDatabase(7)

            assertEquals(emptyList<Pair<Long, String>>(), center.posted)
            assertEquals(listOf(request(7, date(2025, 3, 2, 9))), center.pending)
        }

    @Test
    fun `Without a database a repeating alarm not yet due is left as it is`() =
        withRecordedAlarm(noon.plusSeconds(1), daily()) {
            postWithoutDatabase(7)

            assertEquals(emptyList<String>(), center.calls)
            assertEquals(listOf(ReminderRequest(7, noon.plusSeconds(1), daily())), center.pending)
        }

    @Test
    fun `Without a database and with Allow Notifications off no next alarm is set`() =
        withRecordedAlarm(noon, daily()) {
            store.values["AllowNotifications"] = false

            postWithoutDatabase(7)

            assertEquals(emptyList<String>(), center.calls)
            assertEquals(listOf(ReminderRequest(7, noon, daily())), center.pending)
        }

    @Test
    fun `Without a database a failed post is logged and the next alarm is still set`() =
        withRecordedAlarm(noon, daily()) {
            center.unpostableIds += 7

            postWithoutDatabase(7)

            assertEquals(listOf("Posting prayer 7 failed: IllegalStateException"), messages)
            assertEquals(listOf("post 7", "add 7"), center.calls)
        }

    @Test
    fun `A next alarm that cannot be set is logged and the next rebuild sets it`() = withCopy(FRESH) {
        val id = insertPrayer()
        setAlarm(id, date(2025, 3, 1, 9), daily())
        center.refusedIds += id

        postWithoutDatabase(id)

        assertEquals(listOf("Scheduling prayer $id failed: IllegalStateException"), messages)
        assertEquals(emptyList<ReminderRequest>(), center.pending)

        center.refusedIds.clear()
        reconcile()

        assertEquals(listOf(request(id, date(2025, 3, 2, 9))), center.pending)
        assertEquals(listOf(id to "Time to pray"), center.posted)
    }

    @Test
    fun `Without a database a due alarm posts the generic text once and leaves the others`() {
        withRecordedAlarm(noon.minusSeconds(60)) {
            val other = ReminderRequest(8, noon.minusSeconds(60))
            center.pending += other

            postWithoutDatabase(7)
            postWithoutDatabase(7)

            assertEquals(listOf(7L to "Time to pray"), center.posted)
            assertEquals(listOf("post 7"), center.calls)
            assertEquals(listOf(other), center.pending)
        }
    }

    @Test
    fun `Without a database an alarm is due from its fire time through the 24th hour after it`() {
        val cases = listOf(
            noon.plusMillis(1) to false,
            noon to true,
            noon.minusSeconds(24 * 60 * 60) to true,
            noon.minusSeconds(24 * 60 * 60).minusMillis(1) to false,
        )
        for ((fireAt, isDue) in cases) {
            withRecordedAlarm(fireAt) {
                postWithoutDatabase(7)

                assertEquals("$fireAt", if (isDue) listOf(7L to "Time to pray") else emptyList(), center.posted)
                assertEquals(
                    "$fireAt",
                    if (isDue) emptyList() else listOf(ReminderRequest(7, fireAt)),
                    center.pending,
                )
            }
        }
    }

    @Test
    fun `Without a database a prayer with no recorded alarm gets nothing`() = withRecordedAlarm(noon) {
        postWithoutDatabase(8)

        assertEquals(emptyList<String>(), center.calls)
        assertEquals(listOf(ReminderRequest(7, noon)), center.pending)
    }

    @Test
    fun `Without a database nothing is posted while Allow Notifications is off`() = withRecordedAlarm(noon) {
        store.values["AllowNotifications"] = false

        postWithoutDatabase(7)

        assertEquals(emptyList<String>(), center.calls)
        assertEquals(listOf(ReminderRequest(7, noon)), center.pending)
    }

    @Test
    fun `Without a database a failed post is logged by prayer ID only`() = withRecordedAlarm(noon) {
        center.unpostableIds += 7

        postWithoutDatabase(7)

        assertEquals(listOf("Posting prayer 7 failed: IllegalStateException"), messages)
        assertEquals(listOf(ReminderRequest(7, noon)), center.pending)
    }

    @Test
    fun `A reminder posted without a database is not posted again and the next alarm is set`() = withCopy(FRESH) {
        val id = insertPrayer()
        setAlarm(id, date(2025, 3, 1, 9))

        postWithoutDatabase(id)
        reconcile()

        assertEquals(listOf(id to "Time to pray"), center.posted)
        assertEquals(listOf(request(id, date(2025, 3, 2, 9))), center.pending)
    }

    @Test
    fun `Protecting a card leaves the same reminders pending`() = withCopy(FRESH) {
        insertPrayer(hour = 13)
        insertPrayer(hour = 14)
        reconcile()
        val before = center.pending.toList()

        execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1")
        reconcile()

        assertEquals(before, center.pending)
    }

    @Test
    fun `Taking protection off brings the title back to the next reminder`() = withCopy(FRESH) {
        val id = insertPrayer()
        execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1")
        reconcile(instant(date(2025, 2, 28, 12)))
        execute("UPDATE PrayerCard SET ProtectionMode = 0 WHERE Id = 1")

        reconcile()

        assertEquals(listOf(id to "Heal"), center.posted)
    }

    /** Later than the 09:00 fire that [noon] looks back on, so a set time taken from it hides that fire. */
    private val edited = date(2025, 3, 1, 10)

    private fun Rig.edit(prayerId: Long, change: String) =
        execute("UPDATE PrayerRequest SET $change, UpdatedAt = ${edited.ticks} WHERE Id = $prayerId")

    private fun Rig.setTimes() = preferences.reminderSetTicks.values.toList()

    @Test
    fun `With no stored set time the first rebuild takes the prayer's last update time`() = withCopy(FRESH) {
        val id = insertPrayer()
        edit(id, "Title = 'Heal'")

        reconcile()

        assertEquals(listOf(edited.ticks), setTimes())
        assertEquals(emptyList<Long>(), tagged(1))
    }

    @Test
    fun `A later title change does not move the set time`() = withCopy(FRESH) {
        val id = insertPrayer()
        reconcile()

        edit(id, "Title = 'Healed'")
        reconcile()

        assertEquals(listOf(date(2025, 1, 1).ticks), setTimes())
        assertEquals(listOf(id), tagged(1))
    }

    @Test
    fun `A changed schedule gets a new set time`() {
        val cases = listOf(
            PrayerFrequency.Daily to "PrayerFrequency = 2",
            PrayerFrequency.Weekly to "NotifyDayOfWeek = 6",
            PrayerFrequency.Monthly to "NotifyDayOfMonth = 1",
            PrayerFrequency.Daily to "NotifyHour = 8",
            PrayerFrequency.Daily to "NotifyMinute = 30",
            PrayerFrequency.OneTime to "NotifyDate = ${date(2025, 4, 2).ticks}",
            PrayerFrequency.Yearly to "NotifyDate = ${date(2025, 3, 2).ticks}",
        )
        for ((frequency, change) in cases) {
            withCopy(FRESH) {
                val id = insertPrayer(frequency = frequency, notifyDate = date(2025, 4, 1))
                reconcile()

                edit(id, change)
                reconcile()

                assertEquals("$frequency $change", listOf(edited.ticks), setTimes())
            }
        }
    }

    @Test
    fun `A reminder turned off, answered or archived gets a new set time when it comes back`() {
        val cases = listOf(
            "UPDATE PrayerRequest SET CanNotify = 0" to "UPDATE PrayerRequest SET CanNotify = 1",
            "UPDATE PrayerRequest SET IsAnswered = 1" to "UPDATE PrayerRequest SET IsAnswered = 0",
            "UPDATE PrayerCard SET BoxId = 2 WHERE Id = 1" to "UPDATE PrayerCard SET BoxId = 1 WHERE Id = 1",
        )
        for ((away, back) in cases) {
            withCopy(FRESH) {
                store.values["ArchivedFolderId"] = 2
                val id = insertPrayer()
                reconcile()

                execute(away)
                reconcile()
                assertEquals(away, emptyList<Long>(), setTimes())

                execute(back)
                edit(id, "Title = 'Heal'")
                reconcile()
                assertEquals(away, listOf(edited.ticks), setTimes())
            }
        }
    }

    @Test
    fun `A set time that cannot be read is taken from the prayer again`() {
        for (stored in listOf<Any>("Heal", "1:1:,,9,0=Heal", 7)) {
            withCopy(FRESH) {
                insertPrayer()
                store.values[SET_TICKS] = stored

                reconcile()

                assertEquals("$stored", listOf(date(2025, 1, 1).ticks), setTimes())
            }
        }
    }

    @Test
    fun `With no reminder on nothing is listed, kept or recorded`() = withCopy(FRESH) {
        insertPrayer()
        reconcile()
        execute("UPDATE PrayerRequest SET CanNotify = 0")

        reconcile()

        assertEquals(emptyList<Long>(), tagged(1))
        assertEquals(emptyList<Long>(), setTimes())
        assertEquals(emptyList<ReminderRequest>(), center.pending)
    }

    @Test
    fun aPlanWritesNoSetTime() = withCopy(FRESH) {
        insertPrayer()

        pendingRequests()

        assertEquals(emptyList<String>(), store.writtenKeys)
    }

    @Test
    fun aShownTitleGoesOnceItsCardIsProtectedAndTheOtherStays() {
        val protections = listOf(
            "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1",
            "UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 1",
            "UPDATE CardBox SET ProtectAllCards = 1, CardProtectionMode = 1 WHERE Id = 1",
            "UPDATE CardBox SET ProtectAllCards = 1, CardProtectionMode = 2 WHERE Id = 1",
        )
        for (sql in protections) {
            withCopy(FRESH) {
                val protected = insertPrayer()
                // On no card, which protects nothing.
                val other = insertPrayer(cardId = 99)
                center.shown[protected] = "Heal"
                center.shown[other] = "Heal"
                execute(sql)

                reconcile()

                assertEquals(sql, mapOf<Long, String?>(other to "Heal"), center.shown)
            }
        }
    }

    @Test
    fun aShownReminderGoesOnceItsPrayerGetsNoneOrHasAnotherText() {
        val changes = listOf(
            "DELETE FROM PrayerRequest WHERE Id = %d",
            "UPDATE PrayerRequest SET IsAnswered = 1 WHERE Id = %d",
            "UPDATE PrayerRequest SET CanNotify = 0 WHERE Id = %d",
            "UPDATE PrayerRequest SET Title = 'Healed' WHERE Id = %d",
            "UPDATE PrayerCard SET BoxId = 2 WHERE Id = 1",
        )
        for (change in changes) {
            for (text in listOf("Heal", ReminderScheduler.protectedBody)) {
                // A Time to pray notification of a prayer that only has a new title stays.
                if (text == ReminderScheduler.protectedBody && "Title" in change) continue
                withCopy(FRESH) {
                    val case = "$change, $text"
                    store.values["ArchivedFolderId"] = 2
                    val id = insertPrayer()
                    val other = insertPrayer(cardId = 99)
                    center.shown[id] = text
                    center.shown[other] = "Heal"
                    execute(change.format(id))

                    reconcile()

                    assertEquals(case, mapOf<Long, String?>(other to "Heal"), center.shown)
                }
            }
        }
    }

    @Test
    fun aTimeToPrayNotificationOfAPrayerThatKeepsItsReminderStays() = withCopy(FRESH) {
        val id = insertPrayer()
        execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1")
        center.shown[id] = ReminderScheduler.protectedBody

        reconcile()
        reconcile()

        assertEquals(emptyList<Long>(), center.removed)
    }

    @Test
    fun aShownReminderOfAPrayerThatCannotBeDecodedGoes() {
        for ((damage, _) in damages) {
            withCopy(FRESH) {
                val damaged = insertPrayer()
                val other = insertPrayer()
                center.shown[damaged] = "Heal"
                center.shown[other] = "Heal"
                execute("UPDATE PrayerRequest SET $damage WHERE Id = $damaged")

                reconcile()

                assertEquals(damage, mapOf<Long, String?>(other to "Heal"), center.shown)
            }
        }
    }

    @Test
    fun aRebuildThatCannotReadTheDatabaseRemovesNoShownReminder() {
        val damage = listOf(
            "ALTER TABLE PrayerRequest RENAME TO Renamed",
            "ALTER TABLE PrayerRequest RENAME COLUMN Title TO Renamed",
            "ALTER TABLE CardBox RENAME TO Renamed",
        )
        for (sql in damage) {
            withCopy(FRESH) {
                val id = insertPrayer()
                center.shown[id] = "Old"
                execute(sql)

                assertThrows(sql, Exception::class.java) { reconcile() }

                assertEquals(sql, emptyList<Long>(), center.removed)
            }
        }
    }

    @Test
    fun aFailedRemovalOrListingIsLoggedByClassAndEveryAlarmIsStillSet() = withCopy(FRESH) {
        val first = insertPrayer()
        val second = insertPrayer()
        center.shown[first] = "Old"
        center.shown[second] = "Old"
        center.unremovableIds += first

        reconcile()

        assertEquals(listOf("Removing the notification of prayer $first failed: IllegalStateException"), messages)
        assertEquals(listOf(second), center.removed)
        assertEquals(listOf(first, second), center.pending.map { it.prayerId })

        messages.clear()
        center.pending.clear()
        center.listingFailure = IOException("Heal")

        reconcile()

        assertEquals(listOf("Listing the shown reminders failed: IOException"), messages)
        assertEquals(listOf(first, second), center.pending.map { it.prayerId })
    }

    @Test
    fun aDueReminderPostsItsCurrentTextAfterItsOldNotificationGoes() = withCopy(FRESH) {
        val id = insertPrayer()
        center.pending += request(id, date(2025, 3, 1, 9))
        center.shown[id] = "Old"

        reconcile()

        assertEquals(listOf(id to "Heal"), center.posted)
        assertEquals(mapOf<Long, String?>(id to "Heal"), center.shown)
    }

    @Test
    fun withNoReminderShownNoneIsRemoved() = withCopy(FRESH) {
        val id = insertPrayer()

        reconcile()

        assertEquals(emptyList<Long>(), center.removed)
        assertEquals(listOf(id), center.pending.map { it.prayerId })
    }
}
