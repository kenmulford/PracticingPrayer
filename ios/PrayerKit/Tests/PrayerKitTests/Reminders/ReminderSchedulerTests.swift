import Foundation
import GRDB
import Testing
@testable import PrayerKit

private func repoRoot() -> URL {
    var url = URL(fileURLWithPath: #filePath)
    for _ in 0..<6 { url.deleteLastPathComponent() }
    return url
}

private func withCopy<T>(_ file: String, _ body: (PrayerDatabase) async throws -> T) async throws -> T {
    let source = repoRoot().appendingPathComponent("contracts/db/\(file)")
    let path = FileManager.default.temporaryDirectory
        .appendingPathComponent("pk_reminders_\(UUID().uuidString).db").path
    try FileManager.default.copyItem(at: source, to: URL(fileURLWithPath: path))
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: path + suffix)
        }
    }
    let database = try PrayerDatabase(path: path)
    defer { try? database.close() }
    return try await body(database)
}

private func withPreferences<T>(_ body: (AppPreferences) async throws -> T) async rethrows -> T {
    let name = "ReminderSchedulerTests.\(UUID().uuidString)"
    let defaults = UserDefaults(suiteName: name)!
    defer { defaults.removePersistentDomain(forName: name) }
    return try await body(AppPreferences(defaults: defaults))
}

private final class FakeReminderCenter: ReminderCenter, @unchecked Sendable {
    private let lock = NSLock()
    private var storage: [ReminderRequest] = []
    var failingIdentifiers: Set<String> = []

    var pending: [ReminderRequest] { lock.withLock { storage } }

    func seed(_ request: ReminderRequest) { lock.withLock { storage.append(request) } }

    func removeAllPendingRequests() async { lock.withLock { storage.removeAll() } }

    func add(_ request: ReminderRequest) async throws {
        struct Rejected: Error {}
        if failingIdentifiers.contains(request.identifier) { throw Rejected() }
        lock.withLock { storage.removeAll { $0.identifier == request.identifier }; storage.append(request) }
    }
}

private let calendar: Calendar = {
    var c = Calendar(identifier: .gregorian)
    c.timeZone = .current
    return c
}()

private func date(_ y: Int, _ m: Int, _ d: Int, _ h: Int = 0, _ min: Int = 0) -> Date {
    calendar.date(from: DateComponents(year: y, month: m, day: d, hour: h, minute: min))!
}

private func record(
    id: Int64 = 1, title: String = "Heal", canNotify: Bool = true, frequency: PrayerFrequency,
    answered: Bool = false, hour: Int? = nil, minute: Int? = nil, dayOfWeek: Int? = nil,
    dayOfMonth: Int? = nil, notifyDate: Date? = nil, createdAt: Date = date(2026, 9, 1, 8)
) -> PrayerRequestRecord {
    PrayerRequestRecord(
        id: id, prayerCardId: 1, title: title, details: nil, canNotify: canNotify,
        prayerFrequency: frequency, isAnswered: answered, answeredAtTicks: nil,
        notifyHour: hour, notifyMinute: minute, notifyDayOfWeek: dayOfWeek,
        notifyDayOfMonth: dayOfMonth, notifyDateTicks: notifyDate?.ticks, isImported: false,
        createdAtTicks: createdAt.ticks, updatedAtTicks: createdAt.ticks)
}

private func requests(_ r: PrayerRequestRecord, hour: Int = 9, minute: Int = 0, now: Date) throws -> [ReminderRequest] {
    try ReminderTrigger.requests(for: r, hour: hour, minute: minute, now: now, calendar: calendar)
}

private func request(_ r: PrayerRequestRecord, hour: Int = 9, minute: Int = 0, now: Date) throws -> ReminderRequest? {
    try requests(r, hour: hour, minute: minute, now: now).first
}

private func monthlyOnDay(_ day: Int) -> String {
    "UPDATE PrayerRequest SET PrayerFrequency = \(PrayerFrequency.monthly.rawValue), NotifyDayOfMonth = \(day)"
}

private func insertNotifying(_ database: PrayerDatabase, count: Int) throws {
    let ticks = date(2025, 1, 1).ticks
    try database.dbQueue.write { db in
        for n in 1...count {
            try db.execute(
                sql: """
                    INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency,
                        NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate,
                        IsImported, IsAnswered, AnsweredAt, CreatedAt, UpdatedAt)
                    VALUES (1, ?, NULL, 1, 1, 9, 0, -1, -1, NULL, 0, 0, NULL, ?, ?)
                    """,
                arguments: ["Prayer \(n)", ticks, ticks])
        }
    }
}

private func tagRows(_ database: PrayerDatabase, tag: Int64) throws -> [Int64] {
    try database.dbQueue.read {
        try Int64.fetchAll($0, sql: "SELECT PrayerRequestId FROM PrayerCardTag WHERE PrayerTagId = ? ORDER BY PrayerRequestId", arguments: [tag])
    }
}

private func scheduler(
    _ database: PrayerDatabase, _ preferences: AppPreferences, _ center: FakeReminderCenter
) -> ReminderScheduler {
    ReminderScheduler(database: database, preferences: preferences, center: center, calendar: calendar, log: { _ in })
}

@Suite struct ReminderSchedulerTests {
    @Test func oneTimeFiresAtNotifyDatePlusTime() throws {
        let r = record(frequency: .oneTime, hour: 7, minute: 30, notifyDate: date(2026, 11, 5))
        let result = try #require(try request(r, hour: 7, minute: 30, now: date(2026, 10, 28)))
        #expect(result.dateComponents == DateComponents(year: 2026, month: 11, day: 5, hour: 7, minute: 30))
        #expect(result.repeats == false)
        #expect(result.identifier == "1")
        #expect(result.title == "Practicing Prayer")
        #expect(result.body == "Heal")
    }

    @Test func oneTimePastFireSchedulesNothing() throws {
        let r = record(frequency: .oneTime, notifyDate: date(2026, 10, 1))
        #expect(try request(r, now: date(2026, 10, 28)) == nil)
    }

    @Test func dailyAndWeeklyRepeatOnCalendar() throws {
        let daily = try #require(try request(record(frequency: .daily), hour: 8, minute: 15, now: date(2026, 10, 28)))
        #expect(daily.dateComponents == DateComponents(hour: 8, minute: 15))
        #expect(daily.repeats)
        let weekly = try #require(try request(record(frequency: .weekly, dayOfWeek: 3), now: date(2026, 10, 28)))
        #expect(weekly.dateComponents == DateComponents(hour: 9, minute: 0, weekday: 4))
        #expect(weekly.repeats)
    }

    // 2026-09-01 is a Tuesday, so a 09:00 reminder first fires that day when created before 09:00, else Wednesday.
    @Test(arguments: [nil, -1, 7] as [Int?], [
        (hour: 8, weekday: 3, now: date(2026, 10, 27, 10)), (hour: 8, weekday: 3, now: date(2026, 10, 29, 8)),
        (hour: 9, weekday: 4, now: date(2026, 10, 27, 10)), (hour: 9, weekday: 4, now: date(2026, 10, 29, 8)),
        (hour: 20, weekday: 4, now: date(2026, 10, 27, 10)), (hour: 20, weekday: 4, now: date(2026, 10, 29, 8)),
    ])
    func `Weekly prayer with no chosen weekday is scheduled on the weekday of its first fire`(
        dayOfWeek: Int?, created: (hour: Int, weekday: Int, now: Date)
    ) throws {
        let r = record(frequency: .weekly, dayOfWeek: dayOfWeek, createdAt: date(2026, 9, 1, created.hour))
        let result = try #require(try request(r, now: created.now))
        #expect(result.dateComponents == DateComponents(hour: 9, minute: 0, weekday: created.weekday))
        #expect(result.repeats)
    }

    @Test func monthlyWithoutDayUsesCreatedAtDay() throws {
        let r = record(id: 7, frequency: .monthly, dayOfMonth: 0, createdAt: date(2026, 9, 17, 8))
        let result = try #require(try request(r, now: date(2026, 10, 28)))
        #expect(result.identifier == "monthly_7")
        #expect(result.dateComponents == DateComponents(day: 17, hour: 9, minute: 0))
        #expect(result.repeats)
        let explicit = try #require(try request(record(frequency: .monthly, dayOfMonth: 5), now: date(2026, 10, 28)))
        #expect(explicit.dateComponents.day == 5)
    }

    @Test func `Day 31 monthly prayer also fires on the last day of each shorter month`() throws {
        let result = try requests(record(id: 7, frequency: .monthly, dayOfMonth: 31), hour: 7, minute: 30, now: date(2026, 10, 28))
        #expect(result.map(\.identifier) == ["monthly_7", "monthly_7_2", "monthly_7_4", "monthly_7_6", "monthly_7_9", "monthly_7_11"])
        #expect(result.map(\.dateComponents) == [
            DateComponents(day: 31, hour: 7, minute: 30),
            DateComponents(year: 2027, month: 2, day: 28, hour: 7, minute: 30),
            DateComponents(month: 4, day: 30, hour: 7, minute: 30),
            DateComponents(month: 6, day: 30, hour: 7, minute: 30),
            DateComponents(month: 9, day: 30, hour: 7, minute: 30),
            DateComponents(month: 11, day: 30, hour: 7, minute: 30),
        ])
        #expect(result.map(\.repeats) == [true, false, true, true, true, true])
        #expect(result.allSatisfy { $0.title == "Practicing Prayer" && $0.body == "Heal" })
    }

    @Test(arguments: [
        (day: 28, now: date(2026, 10, 28), count: 1, february: nil as Int?),
        (day: 29, now: date(2026, 10, 28), count: 2, february: 28),
        (day: 29, now: date(2027, 10, 28), count: 1, february: nil),
        (day: 30, now: date(2026, 10, 28), count: 2, february: 28),
        (day: 30, now: date(2027, 10, 28), count: 2, february: 29),
        (day: 31, now: date(2026, 10, 28), count: 6, february: 28),
        (day: 31, now: date(2027, 10, 28), count: 6, february: 29),
    ])
    func `Reminder count and February day follow the prayer's day`(day: Int, now: Date, count: Int, february: Int?) throws {
        let chosen = record(frequency: .monthly, dayOfMonth: day)
        let createdOnDay = record(frequency: .monthly, dayOfMonth: 0, createdAt: date(2026, 8, day, 8))
        for r in [chosen, createdOnDay] {
            let result = try requests(r, now: now)
            #expect(result.count == count)
            #expect(result.first?.identifier == "monthly_1")
            #expect(result.first { $0.identifier == "monthly_1_2" }?.dateComponents.day == february)
        }
    }

    @Test(arguments: [
        (now: date(2027, 2, 28, 8, 59), year: 2027, day: 28),
        (now: date(2027, 2, 28, 9), year: 2028, day: 29),
        (now: date(2028, 2, 29, 10), year: 2029, day: 28),
    ])
    func `February reminder is dated for the next February still ahead`(now: Date, year: Int, day: Int) throws {
        let result = try requests(record(frequency: .monthly, dayOfMonth: 31), now: now)
        let february = try #require(result.first { $0.identifier == "monthly_1_2" })
        #expect(february.dateComponents == DateComponents(year: year, month: 2, day: day, hour: 9, minute: 0))
        #expect(february.repeats == false)
    }

    @Test(arguments: [PrayerFrequency.daily, .weekly, .monthly, .yearly, .oneTime])
    func `Every identifier a rebuild writes names its prayer`(frequency: PrayerFrequency) throws {
        let r = record(id: 7, frequency: frequency, dayOfMonth: 31, notifyDate: date(2026, 12, 31))
        let written = try requests(r, now: date(2026, 10, 28))
        #expect(!written.isEmpty)
        #expect(written.allSatisfy { ReminderTrigger.prayerId(inIdentifier: $0.identifier) == 7 })
    }

    @Test(arguments: ["7", "monthly_7", "7_2", "monthly_7_2", "monthly_7_11", "monthly_7_12"])
    func `A reminder identifier names its prayer`(identifier: String) {
        #expect(ReminderTrigger.prayerId(inIdentifier: identifier) == 7)
    }

    @Test(arguments: [
        "", "monthly_", "legacy", "7_", "7_0", "7_13", "monthly_7_2_2", "weekly_7", "-7", "99999999999999999999",
    ])
    func `Another identifier names no prayer`(identifier: String) {
        #expect(ReminderTrigger.prayerId(inIdentifier: identifier) == nil)
    }

    @Test(arguments: [PrayerFrequency.daily, .weekly, .yearly, .oneTime])
    func `Only monthly prayers get added reminders`(frequency: PrayerFrequency) throws {
        let r = record(frequency: frequency, dayOfMonth: 31, notifyDate: date(2026, 12, 31))
        #expect(try requests(r, now: date(2026, 10, 28)).map(\.identifier) == ["1"])
    }

    @Test(arguments: [date(2026, 10, 1, 8), date(2027, 3, 1, 8)])
    func `Day 31 prayer is recently notified after the last day of a shorter month`(now: Date) throws {
        let r = record(frequency: .monthly, dayOfMonth: 31, createdAt: date(2026, 8, 31, 8))
        let ids = try ReminderTrigger.recentlyNotifiedIds(
            [r], defaultHour: 9, defaultMinute: 0, now: now, calendar: calendar)
        #expect(ids == [1])
    }

    private func withDay31Prayer(
        _ setup: [String] = [], _ body: (PrayerDatabase, AppPreferences, Int64) async throws -> Void
    ) async throws {
        try await withCopy("fresh-install.db") { database in
            try await withPreferences { preferences in
                try insertNotifying(database, count: 1)
                try await database.dbQueue.write { db in
                    for sql in [monthlyOnDay(31)] + setup { try db.execute(sql: sql) }
                }
                let id = try await database.dbQueue.read { try Int64.fetchOne($0, sql: "SELECT Id FROM PrayerRequest") }
                try await body(database, preferences, try #require(id))
            }
        }
    }

    private func day31Identifiers(_ id: Int64) -> Set<String> {
        Set(["", "_2", "_4", "_6", "_9", "_11"].map { "monthly_\(id)\($0)" })
    }

    @Test func `Pending identifiers include the added reminders`() async throws {
        try await withDay31Prayer { database, preferences, id in
            let center = FakeReminderCenter()
            let s = scheduler(database, preferences, center)
            let now = date(2026, 10, 28)
            let derived = try await s.pendingIdentifiers(now: now)
            try await s.reconcile(now: now)
            #expect(derived == day31Identifiers(id))
            #expect(Set(center.pending.map(\.identifier)) == day31Identifiers(id))
        }
    }

    @Test func `Every reminder of a protected card has the generic body`() async throws {
        try await withDay31Prayer(["UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1"]) { database, preferences, _ in
            let center = FakeReminderCenter()
            try await scheduler(database, preferences, center).reconcile(now: date(2026, 10, 28))
            #expect(center.pending.map(\.body) == Array(repeating: ReminderScheduler.protectedBody, count: 6))
        }
    }

    @Test func `A rejected reminder is logged and the others are still scheduled`() async throws {
        try await withDay31Prayer { database, preferences, id in
            let center = FakeReminderCenter()
            center.failingIdentifiers = ["monthly_\(id)_4"]
            var messages: [String] = []
            let s = ReminderScheduler(
                database: database, preferences: preferences, center: center, calendar: calendar,
                log: { messages.append($0) })
            try await s.reconcile(now: date(2026, 10, 28))
            #expect(Set(center.pending.map(\.identifier)) == day31Identifiers(id).subtracting(["monthly_\(id)_4"]))
            #expect(messages.count == 1)
            #expect(messages.first?.contains("monthly_\(id)_4") == true)
        }
    }

    @Test func `Notifications off leaves no reminder and no pending identifier`() async throws {
        try await withDay31Prayer { database, preferences, _ in
            preferences.allowNotifications = false
            let center = FakeReminderCenter()
            let s = scheduler(database, preferences, center)
            try await s.reconcile(now: date(2026, 10, 28))
            #expect(center.pending.isEmpty)
            #expect(try await s.pendingIdentifiers(now: date(2026, 10, 28)).isEmpty)
        }
    }

    @Test func `An archived card gets no reminder and leaves Recently Notified until it is unarchived`() async throws {
        try await withCopy("long-upgraded.db") { database in
            try await withPreferences { preferences in
                preferences.archivedFolderId = 2
                try await database.dbQueue.write { db in
                    try db.execute(
                        sql: "UPDATE PrayerRequest SET CanNotify = (Id = 5), PrayerFrequency = 1, NotifyHour = 9, NotifyMinute = 0")
                }
                let cards = CardMutations(database: database, preferences: preferences)
                let center = FakeReminderCenter()
                let s = scheduler(database, preferences, center)
                let now = date(2026, 10, 28, 12)
                let tag = try #require(try TagStore(database: database).recentlyNotifiedTagId())
                try await s.reconcile(now: now)
                let before = Set(center.pending.map(\.identifier))
                #expect(!before.isEmpty)
                #expect(try tagRows(database, tag: tag) == [5])

                // The requests still pending stand for the ones an earlier version left for an archived card.
                try cards.archive(id: 2, now: now, ownerVerified: false)
                #expect(try await s.pendingIdentifiers(now: now).isEmpty)
                try await s.reconcile(now: now)
                #expect(center.pending.isEmpty)
                #expect(try tagRows(database, tag: tag).isEmpty)

                try cards.unarchive(id: 2, now: now, ownerVerified: false)
                try await s.reconcile(now: now)
                #expect(Set(center.pending.map(\.identifier)) == before)
                #expect(try tagRows(database, tag: tag) == [5])
            }
        }
    }

    @Test(arguments: ["UPDATE PrayerRequest SET IsAnswered = 1", "UPDATE PrayerRequest SET CanNotify = 0"])
    func `Answered or silenced day 31 prayer gets nothing`(setup: String) async throws {
        try await withDay31Prayer([setup]) { database, preferences, _ in
            let center = FakeReminderCenter()
            try await scheduler(database, preferences, center).reconcile(now: date(2026, 10, 28))
            #expect(center.pending.isEmpty)
        }
    }

    @Test func yearlyFiresAtNextAnniversary() throws {
        let r = record(frequency: .yearly, notifyDate: date(2020, 6, 10))
        let result = try #require(try request(r, now: date(2026, 7, 1)))
        #expect(result.dateComponents == DateComponents(year: 2027, month: 6, day: 10, hour: 9, minute: 0))
        #expect(result.repeats == false)
    }

    @Test func yearlyFeb29MapsToFeb28() throws {
        let r = record(frequency: .yearly, notifyDate: date(2024, 2, 29))
        let result = try #require(try request(r, now: date(2026, 1, 1)))
        #expect(result.dateComponents == DateComponents(year: 2026, month: 2, day: 28, hour: 9, minute: 0))
    }

    @Test func yearlyWithoutDateAnchorsOnFirstFire() throws {
        // Created after 09:00 on Mar 10, so the first fire is Mar 11 and the anniversary follows it.
        let r = record(frequency: .yearly, createdAt: date(2026, 3, 10, 20))
        let result = try #require(try request(r, now: date(2026, 3, 12)))
        #expect(result.dateComponents == DateComponents(year: 2027, month: 3, day: 11, hour: 9, minute: 0))
    }

    @Test func reconcileOnLongUpgradedSchedulesMonthly7() async throws {
        try await withCopy("long-upgraded.db") { database in
            try await withPreferences { preferences in
                let center = FakeReminderCenter()
                try await scheduler(database, preferences, center).reconcile(now: date(2025, 3, 1, 12))
                let pending = center.pending
                #expect(pending.count == 1)
                let only = try #require(pending.first)
                #expect(only.identifier == "monthly_7")
                #expect(only.dateComponents == DateComponents(day: 1, hour: 9, minute: 0))
                #expect(only.repeats)
            }
        }
    }

    @Test func pendingIdentifiersMatchReconcileWithoutSideEffects() async throws {
        try await withCopy("long-upgraded.db") { database in
            try await withPreferences { preferences in
                let center = FakeReminderCenter()
                let s = scheduler(database, preferences, center)
                let now = date(2025, 3, 1, 12)
                let derived = try await s.pendingIdentifiers(now: now)
                #expect(preferences.nativeRemindersMigrated == false)
                #expect(center.pending.isEmpty)
                try await s.reconcile(now: now)
                #expect(derived == Set(center.pending.map(\.identifier)))
                #expect(derived == ["monthly_7"])
            }
        }
    }

    @Test func reconcileTwiceYieldsIdenticalPendingSet() async throws {
        try await withCopy("long-upgraded.db") { database in
            try await withPreferences { preferences in
                let center = FakeReminderCenter()
                let s = scheduler(database, preferences, center)
                try await s.reconcile(now: date(2025, 3, 1, 12))
                let first = center.pending
                try await s.reconcile(now: date(2025, 3, 1, 12))
                #expect(center.pending == first)
            }
        }
    }

    @Test func reconcileWipesLegacyPendingFirst() async throws {
        try await withCopy("long-upgraded.db") { database in
            try await withPreferences { preferences in
                let center = FakeReminderCenter()
                center.seed(ReminderRequest(identifier: "legacy", title: "t", body: "b", dateComponents: DateComponents(hour: 1), repeats: true))
                try await scheduler(database, preferences, center).reconcile(now: date(2025, 3, 1, 12))
                #expect(center.pending.contains { $0.identifier == "legacy" } == false)
            }
        }
    }

    @Test func firstLaunchWipeRunsWhenNotificationsDisallowed() async throws {
        try await withCopy("long-upgraded.db") { database in
            try await withPreferences { preferences in
                preferences.allowNotifications = false
                let center = FakeReminderCenter()
                center.seed(ReminderRequest(identifier: "legacy", title: "t", body: "b", dateComponents: DateComponents(hour: 1), repeats: true))
                try await scheduler(database, preferences, center).reconcile(now: date(2025, 3, 1, 12))
                #expect(center.pending.isEmpty)
                #expect(preferences.nativeRemindersMigrated)
            }
        }
    }

    @Test func disallowedStillRecomputesTag() async throws {
        try await withCopy("long-upgraded.db") { database in
            try await withPreferences { preferences in
                preferences.allowNotifications = false
                try await scheduler(database, preferences, FakeReminderCenter()).reconcile(now: date(2025, 3, 1, 12))
                #expect(try tagRows(database, tag: 6) == [7])
            }
        }
    }

    @Test func recentlyNotifiedOutsideWindowClears() async throws {
        try await withCopy("long-upgraded.db") { database in
            try await withPreferences { preferences in
                let s = scheduler(database, preferences, FakeReminderCenter())
                try await s.reconcile(now: date(2025, 3, 1, 12))
                #expect(try tagRows(database, tag: 6) == [7])
                try await s.reconcile(now: date(2025, 3, 5, 12))
                #expect(try tagRows(database, tag: 6).isEmpty)
            }
        }
    }

    @Test func `A prayer prayed since its reminder fired is not tagged again`() async throws {
        try await withCopy("fresh-install.db") { database in
            try await withPreferences { preferences in
                try insertNotifying(database, count: 2)
                let ids = try await database.dbQueue.read { try Int64.fetchAll($0, sql: "SELECT Id FROM PrayerRequest ORDER BY Id") }
                let tag = try #require(try TagStore(database: database).recentlyNotifiedTagId())
                let recorder = PrayerInteractionRecorder(database: database)
                try recorder.recordPrayed(prayerIds: [ids[0]], now: date(2025, 3, 1, 10))
                try recorder.recordPrayed(prayerIds: [ids[1]], now: date(2025, 3, 1, 8))
                let s = scheduler(database, preferences, FakeReminderCenter())

                try await s.reconcile(now: date(2025, 3, 1, 12))
                #expect(try tagRows(database, tag: tag) == [ids[1]])

                try await s.reconcile(now: date(2025, 3, 2, 12))
                #expect(try tagRows(database, tag: tag) == ids)
            }
        }
    }

    @Test func `Only the 64 reminders that fire soonest are left pending`() async throws {
        try await withCopy("fresh-install.db") { database in
            try await withPreferences { preferences in
                try insertNotifying(database, count: 45)
                let ids = try await database.dbQueue.read { try Int64.fetchAll($0, sql: "SELECT Id FROM PrayerRequest ORDER BY Id") }
                let monthly = ids.prefix(5)
                try await database.dbQueue.write {
                    try $0.execute(sql: monthlyOnDay(31) + " WHERE Id <= ?", arguments: [monthly.last])
                }
                let center = FakeReminderCenter()
                let s = scheduler(database, preferences, center)
                let now = date(2026, 10, 28, 12)

                try await s.reconcile(now: now)

                let pending = Set(center.pending.map(\.identifier))
                let soonest = Set(
                    ids.dropFirst(5).map { "\($0)" }
                        + monthly.flatMap { id in ["", "_11", "_2", "_4"].map { "monthly_\(id)\($0)" } })
                #expect(pending.count == 64)
                #expect(pending.isSuperset(of: soonest))
                // The four places left go to June 30, which comes before September 30.
                #expect(pending.subtracting(soonest).allSatisfy { $0.hasSuffix("_6") })
                #expect(try await s.pendingIdentifiers(now: now) == pending)
            }
        }
    }

    @Test func `A day a month lacks is not the next fire of a repeating reminder`() throws {
        let main = try #require(try request(record(frequency: .monthly, dayOfMonth: 31), now: date(2027, 2, 1)))
        #expect(ReminderTrigger.nextFire(main, after: date(2027, 2, 1), calendar: calendar) == date(2027, 3, 31, 9))
    }

    @Test func oneFailureDoesNotStopOthers() async throws {
        try await withCopy("fresh-install.db") { database in
            try await withPreferences { preferences in
                try insertNotifying(database, count: 2)
                let ids = try await database.dbQueue.read { try Int64.fetchAll($0, sql: "SELECT Id FROM PrayerRequest ORDER BY Id") }
                let center = FakeReminderCenter()
                center.failingIdentifiers = ["\(ids[0])"]
                try await scheduler(database, preferences, center).reconcile(now: date(2025, 3, 1, 12))
                #expect(center.pending.map(\.identifier) == ["\(ids[1])"])
            }
        }
    }

    @Test func noNotifyingPrayersLeavesNothing() async throws {
        try await withCopy("fresh-install.db") { database in
            try await withPreferences { preferences in
                try await database.dbQueue.write {
                    try $0.execute(
                        sql: "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) VALUES (0, 1, 99, ?)",
                        arguments: [date(2025, 1, 1).ticks])
                }
                let center = FakeReminderCenter()
                try await scheduler(database, preferences, center).reconcile(now: date(2025, 3, 1, 12))
                #expect(center.pending.isEmpty)
                #expect(try tagRows(database, tag: 1).isEmpty)
            }
        }
    }

    @Test func answeredAndNonNotifyingNeverTagged() throws {
        let created = date(2025, 1, 1)
        let records = [
            record(id: 1, frequency: .daily, createdAt: created),
            record(id: 2, canNotify: false, frequency: .daily, createdAt: created),
            record(id: 3, frequency: .daily, answered: true, createdAt: created),
        ]
        let ids = try ReminderTrigger.recentlyNotifiedIds(
            records, defaultHour: 9, defaultMinute: 0, now: date(2025, 3, 1, 12), calendar: calendar)
        #expect(ids == [1])
    }

    @Test func missingTimeUsesPreferenceDefault() async throws {
        try await withCopy("fresh-install.db") { database in
            try await withPreferences { preferences in
                preferences.defaultNotifyHour = 6
                preferences.defaultNotifyMinute = 45
                try insertNotifying(database, count: 1)
                try await database.dbQueue.write {
                    try $0.execute(sql: "UPDATE PrayerRequest SET NotifyHour = NULL, NotifyMinute = NULL")
                }
                let center = FakeReminderCenter()
                try await scheduler(database, preferences, center).reconcile(now: date(2025, 3, 1, 12))
                #expect(center.pending.first?.dateComponents == DateComponents(hour: 6, minute: 45))
            }
        }
    }

    private func scheduledBody(setup: String? = nil) async throws -> String? {
        try await withCopy("fresh-install.db") { database in
            try await withPreferences { preferences in
                try insertNotifying(database, count: 1)
                if let setup { try await database.dbQueue.write { try $0.execute(sql: setup) } }
                let center = FakeReminderCenter()
                try await scheduler(database, preferences, center).reconcile(now: date(2025, 3, 1, 12))
                return center.pending.first?.body
            }
        }
    }

    @Test func lockedCardUsesGenericBody() async throws {
        let body = try await scheduledBody(setup: "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1")
        #expect(body == ReminderScheduler.protectedBody)
    }

    @Test func hiddenCardUsesGenericBody() async throws {
        let body = try await scheduledBody(setup: "UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 1")
        #expect(body == ReminderScheduler.protectedBody)
    }

    @Test func unprotectedCardInProtectAllBoxUsesGenericBody() async throws {
        let body = try await scheduledBody(
            setup: "UPDATE CardBox SET ProtectAllCards = 1, CardProtectionMode = 1 WHERE Id = 1")
        #expect(body == ReminderScheduler.protectedBody)
    }

    @Test func unprotectedCardKeepsTitleBody() async throws {
        let body = try await scheduledBody()
        #expect(body == "Prayer 1")
    }

    private func isTagged(_ r: PrayerRequestRecord, now: Date, lastPrayed: Date? = nil) throws -> Bool {
        try ReminderTrigger.recentlyNotifiedIds(
            [r], defaultHour: 9, defaultMinute: 0, now: now, calendar: calendar,
            lastPrayedTicks: lastPrayed.map { [r.id: $0.ticks] } ?? [:]) == [r.id]
    }

    // The default creation day, 2026-09-01, is a Tuesday.
    @Test(arguments: [
        (dayOfWeek: 4, now: date(2026, 9, 10, 10), tagged: true),
        (dayOfWeek: 4, now: date(2026, 9, 11, 9), tagged: true),
        (dayOfWeek: 4, now: date(2026, 9, 11, 9, 1), tagged: false),
        (dayOfWeek: 4, now: date(2026, 9, 10, 8), tagged: false),
        (dayOfWeek: 4, now: date(2026, 9, 8, 10), tagged: false),
        (dayOfWeek: 0, now: date(2026, 9, 13, 10), tagged: true),
        (dayOfWeek: 6, now: date(2026, 9, 12, 10), tagged: true),
    ])
    func `Weekly prayer is recently notified after its chosen weekday`(dayOfWeek: Int, now: Date, tagged: Bool) throws {
        #expect(try isTagged(record(frequency: .weekly, dayOfWeek: dayOfWeek), now: now) == tagged)
    }

    @Test(arguments: [
        (day: 15, now: date(2026, 9, 15, 10), tagged: true),
        (day: 15, now: date(2026, 10, 1, 10), tagged: false),
        (day: 15, now: date(2026, 10, 15, 8), tagged: false),
        (day: 31, now: date(2026, 9, 30, 10), tagged: true),
        (day: 31, now: date(2026, 10, 1, 10), tagged: false),
        (day: 31, now: date(2027, 3, 1, 8), tagged: true),
        (day: 30, now: date(2028, 2, 29, 10), tagged: true),
    ])
    func `Monthly prayer is recently notified after its chosen day`(day: Int, now: Date, tagged: Bool) throws {
        #expect(try isTagged(record(frequency: .monthly, dayOfMonth: day), now: now) == tagged)
    }

    @Test(arguments: [
        (frequency: PrayerFrequency.weekly, fireDay: date(2026, 9, 3, 10)),
        (frequency: .monthly, fireDay: date(2026, 9, 15, 10)),
    ])
    func `Chosen-day prayer is not recently notified before that day first comes`(
        frequency: PrayerFrequency, fireDay: Date
    ) throws {
        let earlier = record(frequency: frequency, dayOfWeek: 4, dayOfMonth: 15)
        #expect(try !isTagged(earlier, now: date(2026, 9, 1, 10)))
        let afterThatDaysFire = record(frequency: frequency, dayOfWeek: 4, dayOfMonth: 15, createdAt: fireDay)
        #expect(try !isTagged(afterThatDaysFire, now: fireDay.addingTimeInterval(3600)))
    }

    @Test(arguments: [
        (frequency: PrayerFrequency.weekly, now: date(2026, 9, 10, 12)),
        (frequency: .monthly, now: date(2026, 9, 15, 12)),
    ])
    func `Chosen-day prayer is not recently notified once prayed, answered or switched off`(
        frequency: PrayerFrequency, now: Date
    ) throws {
        let r = record(frequency: frequency, dayOfWeek: 4, dayOfMonth: 15)
        #expect(try isTagged(r, now: now, lastPrayed: now.addingTimeInterval(-4 * 3600)))
        #expect(try !isTagged(r, now: now, lastPrayed: now.addingTimeInterval(-2 * 3600)))
        let answered = record(frequency: frequency, answered: true, dayOfWeek: 4, dayOfMonth: 15)
        #expect(try !isTagged(answered, now: now))
        let off = record(canNotify: false, frequency: frequency, dayOfWeek: 4, dayOfMonth: 15)
        #expect(try !isTagged(off, now: now))
    }

    @Test(arguments: [nil, -1, 7] as [Int?])
    func `Weekly prayer with no chosen weekday counts from its first fire`(dayOfWeek: Int?) throws {
        let r = record(frequency: .weekly, dayOfWeek: dayOfWeek)
        #expect(try isTagged(r, now: date(2026, 9, 8, 10)))
        #expect(try !isTagged(r, now: date(2026, 9, 10, 10)))
    }

    @Test(arguments: [nil, -1, 0, 32] as [Int?])
    func `Monthly prayer with no chosen day counts from its first fire`(dayOfMonth: Int?) throws {
        let r = record(frequency: .monthly, dayOfMonth: dayOfMonth)
        #expect(try isTagged(r, now: date(2026, 10, 1, 10)))
        #expect(try !isTagged(r, now: date(2026, 10, 15, 10)))
    }

    @Test(arguments: [
        (frequency: PrayerFrequency.oneTime, now: date(2026, 9, 1, 10), tagged: true),
        (frequency: .oneTime, now: date(2026, 9, 15, 10), tagged: false),
        (frequency: .daily, now: date(2026, 9, 10, 10), tagged: true),
        (frequency: .yearly, now: date(2027, 9, 1, 10), tagged: true),
        (frequency: .yearly, now: date(2026, 9, 15, 10), tagged: false),
    ])
    func `One-time, daily and yearly prayers ignore a chosen day`(
        frequency: PrayerFrequency, now: Date, tagged: Bool
    ) throws {
        #expect(try isTagged(record(frequency: frequency, dayOfWeek: 4, dayOfMonth: 15), now: now) == tagged)
    }

    // 2026-09-16 is a Wednesday, so both reminders are turned on six hours after that day's 09:00.
    @Test(arguments: [
        (frequency: PrayerFrequency.weekly, nextFire: date(2026, 9, 23, 9)),
        (frequency: .monthly, nextFire: date(2026, 10, 16, 9)),
    ])
    func `A chosen-day reminder is recently notified only by a fire after it was set`(
        frequency: PrayerFrequency, nextFire: Date
    ) async throws {
        try await withCopy("fresh-install.db") { database in
            try await withPreferences { preferences in
                let store = PrayerStore(database: database)
                var draft = PrayerDraft(prayerCardId: 1, title: "Heal")
                let id = try store.create(draft, now: date(2026, 8, 1, 8))
                let tag = try #require(try TagStore(database: database).recentlyNotifiedTagId())
                let s = scheduler(database, preferences, FakeReminderCenter())
                let turnedOn = date(2026, 9, 16, 15)
                draft.reminder = PrayerReminder(
                    canNotify: true, frequency: frequency, hour: 9, minute: 0, dayOfWeek: 3, dayOfMonth: 16)

                try store.update(id: id, with: draft, now: turnedOn)
                try await s.reconcile(now: turnedOn)
                #expect(try tagRows(database, tag: tag).isEmpty)

                try await s.reconcile(now: nextFire.addingTimeInterval(3600))
                #expect(try tagRows(database, tag: tag) == [id])

                // A later edit that leaves the schedule alone keeps the fire counted.
                draft.title = "Healing"
                try store.update(id: id, with: draft, now: nextFire.addingTimeInterval(7200))
                try await s.reconcile(now: nextFire.addingTimeInterval(7200))
                #expect(try tagRows(database, tag: tag) == [id])
            }
        }
    }

    @Test(arguments: [true, false])
    func `A rebuild tags saved chosen-day reminders by the day they fire`(allowNotifications: Bool) async throws {
        try await withCopy("fresh-install.db") { database in
            try await withPreferences { preferences in
                preferences.allowNotifications = allowNotifications
                try insertNotifying(database, count: 2)
                let ids = try await database.dbQueue.read { try Int64.fetchAll($0, sql: "SELECT Id FROM PrayerRequest ORDER BY Id") }
                try await database.dbQueue.write {
                    try $0.execute(
                        sql: "UPDATE PrayerRequest SET PrayerFrequency = ?, NotifyDayOfWeek = 5 WHERE Id = ?",
                        arguments: [PrayerFrequency.weekly.rawValue, ids[0]])
                    try $0.execute(sql: monthlyOnDay(31) + " WHERE Id = ?", arguments: [ids[1]])
                }
                let tag = try #require(try TagStore(database: database).recentlyNotifiedTagId())
                let s = scheduler(database, preferences, FakeReminderCenter())

                // Both were created on Wednesday 2025-01-01. 2025-02-28 is a Friday and February's last day.
                try await s.reconcile(now: date(2025, 2, 26, 12))
                #expect(try tagRows(database, tag: tag).isEmpty)

                try await s.reconcile(now: date(2025, 2, 28, 12))
                #expect(try tagRows(database, tag: tag) == ids)
            }
        }
    }
}
