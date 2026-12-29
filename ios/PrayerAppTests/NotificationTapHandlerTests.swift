import Foundation
import GRDB
import PrayerKit
import Testing
import UserNotifications
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withDatabase(_ body: (PrayerDatabase) async throws -> Void) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("NotificationTapHandlerTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    try await body(database)
}

@MainActor
private func notifiedTagCount(_ database: PrayerDatabase, prayerId: Int64) throws -> Int {
    try database.dbQueue.read { db in
        try Int.fetchOne(
            db,
            sql: """
                SELECT COUNT(*) FROM PrayerCardTag t JOIN PrayerTag g ON g.Id = t.PrayerTagId
                WHERE t.PrayerRequestId = ? AND LOWER(g.Name) = LOWER(?)
                """,
            arguments: [prayerId, TagStore.recentlyNotifiedName]) ?? 0
    }
}

/// Daily and created two days ago, so it last fired within 24 hours whatever time the test runs.
@MainActor
private func addDuePrayer(_ title: String, cardId: Int64 = 2, in database: PrayerDatabase) throws -> Int64 {
    try PrayerStore(database: database).create(
        PrayerDraft(
            prayerCardId: cardId, title: title,
            reminder: PrayerReminder(canNotify: true, frequency: .daily, hour: 9, minute: 0)),
        now: .now.addingTimeInterval(-2 * 86_400))
}

/// The ids offered in Prayer Time, or nil when the answer opens a page instead.
private func offeredIds(_ answer: NotificationTapHandler.Answer) -> [Int64]? {
    guard case .offer(let prayers) = answer else { return nil }
    return prayers.map(\.record.id)
}

@MainActor
private func tapOffer(_ harness: ReminderHarness) async -> [Int64] {
    offeredIds(await NotificationTapHandler().answerTap(harness.services)) ?? []
}

/// Takes the tap of the reminder with this identifier as the shell does.
@MainActor
private func tap(
    _ identifier: String, in harness: ReminderHarness, handler: NotificationTapHandler = NotificationTapHandler()
) async -> NotificationTapHandler.Answer {
    handler.tapped(identifier)
    handler.takeTap(isImportOnScreen: false)
    return await handler.answerTap(harness.services)
}

@MainActor
private final class TapAuthenticator: DeviceOwnerAuthenticating {
    var outcome = DeviceOwnerAuthOutcome.success
    /// Runs while the prompt is up.
    var whileAsking: () -> Void = {}
    private(set) var reasons: [String] = []

    func authenticate(reason: String) async -> DeviceOwnerAuthOutcome {
        reasons.append(reason)
        whileAsking()
        return outcome
    }
}

@MainActor
private func addUnprotectedDuePrayer(_ title: String, in harness: ReminderHarness) throws -> Int64 {
    let card = try harness.mutations.create(CardDraft(title: "\(title) card"), now: .now)
    return try addDuePrayer(title, cardId: card.id, in: harness.database)
}

@MainActor
@Suite struct NotificationTapHandlerTests {
    @Test func `A reminder in the open app shows a banner, is listed and plays its sound`() {
        #expect(NotificationTapHandler.foregroundOptions == [.banner, .list, .sound])
    }

    @Test func `A tap that launches the app offers a prayer due in the last 24 hours`() async throws {
        try await withDatabase { database in
            try SchemaUpkeep.runAtLaunch(on: database)
            let due = try addDuePrayer("tapLaunch", in: database)
            let preferences = AppPreferences(
                defaults: UserDefaults(suiteName: "NotificationTapHandlerTests-\(UUID().uuidString)")!)
            let services = AppServices(
                preferences: preferences, databasePath: database.dbQueue.path, reminderCenter: StubReminderCenter())

            await services.open()
            try #require(services.phase == .open)
            defer { try? services.database.close() }
            let offered = offeredIds(await NotificationTapHandler().answerTap(services))

            #expect(offered?.contains(due) == true)
        }
    }

    @Test(arguments: [true, false])
    func `A return from the background offers a prayer that came due after the last rebuild`(
        allowNotifications: Bool
    ) async throws {
        try await withReminders(allowNotifications: allowNotifications) { harness in
            let due = try addDuePrayer("tapReturn", in: harness.database)

            #expect(await tapOffer(harness).contains(due))
        }
    }

    @Test func `A prayer still tagged from an earlier reminder is not offered`() async throws {
        try await withReminders { harness in
            let tagId = try #require(try TagStore(database: harness.database).recentlyNotifiedTagId())
            let earlier = try PrayerStore(database: harness.database).create(
                PrayerDraft(
                    prayerCardId: 2, title: "tapEarlier", tagIds: [tagId],
                    reminder: PrayerReminder(
                        canNotify: true, frequency: .oneTime, hour: 9, minute: 0,
                        dateTicks: Date.now.addingTimeInterval(-3 * 86_400).ticks)),
                now: .now.addingTimeInterval(-5 * 86_400))

            #expect(await !tapOffer(harness).contains(earlier))
        }
    }

    @Test func `A tap with nothing due offers nothing`() async throws {
        try await withReminders(turnedOn: false) { harness in
            #expect(await tapOffer(harness).isEmpty)
        }
    }

    @Test func `A locked card's prayer is never offered`() async throws {
        try await withReminders { harness in
            _ = try await harness.protectCard()
            let locked = try addDuePrayer("tapLocked", in: harness.database)
            let card = try harness.mutations.create(CardDraft(title: "tapOpenCard"), now: .now)
            let unprotected = try addDuePrayer("tapOpen", cardId: card.id, in: harness.database)

            let offered = await tapOffer(harness)

            #expect(offered.contains(unprotected))
            #expect(!offered.contains(locked))
        }
    }

    @Test(arguments: [false, true])
    func `A taken tap holds imports only when none is on screen`(isImportOnScreen: Bool) async throws {
        try await withReminders { harness in
            let handler = NotificationTapHandler()
            handler.hasPendingTap = true

            handler.takeTap(isImportOnScreen: isImportOnScreen)

            #expect(!handler.hasPendingTap)
            #expect(handler.holdsImports == !isImportOnScreen)
            _ = await handler.answerTap(harness.services)
            #expect(!handler.holdsImports)
        }
    }

    @Test(arguments: [DeviceOwnerAuthOutcome.success, .failed])
    func `Imports are held until the unlock is answered`(outcome: DeviceOwnerAuthOutcome) async throws {
        let authenticator = TapAuthenticator()
        authenticator.outcome = outcome
        try await withReminders(authenticator: authenticator) { harness in
            _ = try await harness.protectCard()
            let locked = try addDuePrayer("tapHeld", in: harness.database)
            let handler = NotificationTapHandler()
            var held: [Bool] = []
            authenticator.whileAsking = { held.append(handler.holdsImports) }

            _ = await tap("\(locked)", in: harness, handler: handler)

            #expect(held == [true])
            #expect(!handler.holdsImports)
        }
    }

    @Test func `A protected prayer's tapped reminder asks to unlock and opens that prayer`() async throws {
        let authenticator = TapAuthenticator()
        try await withReminders(authenticator: authenticator) { harness in
            _ = try await harness.protectCard()
            let locked = try addDuePrayer("tapUnlock", in: harness.database)

            let answer = await tap("\(locked)", in: harness)

            #expect(answer == .page(prayerId: locked))
            #expect(authenticator.reasons == ["Open protected prayer"])
            #expect(harness.services.confidential.isUnlocked)
        }
    }

    @Test(arguments: [DeviceOwnerAuthOutcome.failed, .passcodeNotSet])
    func `A cancelled unlock stays locked and offers only unprotected prayers`(
        outcome: DeviceOwnerAuthOutcome
    ) async throws {
        let authenticator = TapAuthenticator()
        authenticator.outcome = outcome
        try await withReminders(authenticator: authenticator) { harness in
            _ = try await harness.protectCard()
            // The PIN sheet, cancelled.
            harness.services.confidential.pinFallback = { false }
            let locked = try addDuePrayer("tapCancel", in: harness.database)

            #expect(offeredIds(await tap("\(locked)", in: harness)) == [])

            let unprotected = try addUnprotectedDuePrayer("tapOther", in: harness)
            #expect(offeredIds(await tap("\(locked)", in: harness)) == [unprotected])
            #expect(!harness.services.confidential.isUnlocked)
            #expect(authenticator.reasons.count == 2)
        }
    }

    @Test func `A protected prayer's tap in an unlocked session opens it without asking`() async throws {
        let authenticator = TapAuthenticator()
        try await withReminders(authenticator: authenticator) { harness in
            _ = try await harness.protectCard()
            let locked = try addDuePrayer("tapUnlocked", in: harness.database)
            _ = await harness.services.confidential.authenticate(reason: "Test")

            #expect(await tap("\(locked)", in: harness) == .page(prayerId: locked))
            #expect(authenticator.reasons == ["Test"])
        }
    }

    @Test func `An unprotected prayer's tap asks for no unlock, with a protected one also due`() async throws {
        let authenticator = TapAuthenticator()
        try await withReminders(authenticator: authenticator) { harness in
            _ = try await harness.protectCard()
            let unprotected = try addUnprotectedDuePrayer("tapPlain", in: harness)

            #expect(offeredIds(await tap("\(unprotected)", in: harness)) == [unprotected])
            #expect(authenticator.reasons.isEmpty)
        }
    }

    @Test(arguments: ["", "legacy", "999999", "monthly_999999"])
    func `A tap that names no prayer asks for no unlock`(identifier: String) async throws {
        let authenticator = TapAuthenticator()
        try await withReminders(authenticator: authenticator) { harness in
            _ = try await harness.protectCard()

            #expect(offeredIds(await tap(identifier, in: harness)) == [])
            #expect(authenticator.reasons.isEmpty)
        }
    }

    @Test(arguments: [false, true])
    func `A prayer protected after its reminder was delivered still asks`(byCollection: Bool) async throws {
        let authenticator = TapAuthenticator()
        try await withReminders(authenticator: authenticator) { harness in
            let card = try harness.mutations.create(CardDraft(title: "tapLater"), now: .now)
            let prayer = try addDuePrayer("tapLaterPrayer", cardId: card.id, in: harness.database)
            let handler = NotificationTapHandler()
            handler.tapped("\(prayer)")
            if byCollection {
                let hidden = try makeCollection("Tap Hidden", .hidden, in: harness.database)
                try harness.mutations.move(id: card.id, toBox: hidden, now: .now, ownerVerified: false)
            } else {
                try harness.mutations.update(
                    id: card.id, with: CardDraft(title: "tapLater", protectionMode: .lockedVisible), now: .now,
                    ownerVerified: false)
            }
            handler.takeTap(isImportOnScreen: false)

            #expect(await handler.answerTap(harness.services) == .page(prayerId: prayer))
            #expect(authenticator.reasons.count == 1)
        }
    }

    @Test func `Weekly, monthly and shorter-month reminders each open their own prayer`() async throws {
        let authenticator = TapAuthenticator()
        try await withReminders(authenticator: authenticator) { harness in
            _ = try await harness.protectCard()
            @MainActor func add(_ title: String, _ frequency: PrayerFrequency, day: Int) throws -> Int64 {
                try PrayerStore(database: harness.database).create(
                    PrayerDraft(
                        prayerCardId: 2, title: title,
                        reminder: PrayerReminder(
                            canNotify: true, frequency: frequency, hour: 9, minute: 0, dayOfWeek: 3,
                            dayOfMonth: day)),
                    now: .now)
            }
            let weekly = try add("tapWeekly", .weekly, day: 1)
            let monthly = try add("tapMonthly", .monthly, day: 15)
            let lastDay = try add("tapLastDay", .monthly, day: 31)
            await harness.services.reconcileReminders().value
            // The identifiers that reminders already pending carry. April is always a shorter month than 31 days.
            let reminders = [
                ("\(weekly)", weekly), ("monthly_\(monthly)", monthly), ("monthly_\(lastDay)", lastDay),
                ("monthly_\(lastDay)_4", lastDay),
            ]

            for (identifier, prayer) in reminders {
                try #require(harness.center.pendingIdentifiers.contains(identifier))
                harness.services.confidential.relock()
                #expect(await tap(identifier, in: harness) == .page(prayerId: prayer))
            }
            #expect(authenticator.reasons.count == reminders.count)
        }
    }

    @Test(arguments: [false, true])
    func `No page opens when the app locks or a restore starts before it`(isRestore: Bool) async throws {
        let authenticator = TapAuthenticator()
        try await withReminders(authenticator: authenticator) { harness in
            _ = try await harness.protectCard()
            let locked = try addDuePrayer("tapRelock", in: harness.database)
            authenticator.whileAsking = {
                if isRestore {
                    harness.services.beginRestore()
                } else {
                    // Runs after the unlock and before the tap resumes.
                    Task { harness.services.confidential.relock() }
                }
            }

            #expect(offeredIds(await tap("\(locked)", in: harness)) == [])
            #expect(authenticator.reasons.count == 1)
        }
    }

    @Test func `Nothing is offered when the database stops being open during the rebuild`() async throws {
        try await withReminders { harness in
            let handler = NotificationTapHandler()
            handler.takeTap(isImportOnScreen: false)
            harness.center.holdNextRemoval()
            let offer = Task { await handler.answerTap(harness.services) }
            for _ in 0..<200 where !harness.center.isHolding { try await Task.sleep(for: .milliseconds(10)) }
            try #require(harness.center.isHolding)
            #expect(handler.holdsImports)

            harness.services.beginRestore()
            harness.center.release()

            #expect(offeredIds(await offer.value) == [])
            #expect(!handler.holdsImports)
        }
    }

    @Test func missingTagYieldsNoPrayers() async throws {
        try await withDatabase { database in
            let tags = TagStore(database: database)
            try database.dbQueue.write { db in
                try db.execute(sql: "DELETE FROM PrayerTag WHERE LOWER(Name) = LOWER(?)",
                               arguments: [TagStore.recentlyNotifiedName])
            }
            #expect(try tags.recentlyNotifiedTagId() == nil)
            #expect(NotificationTapHandler.recentlyNotifiedPrayers(database: database).isEmpty)
        }
    }

    @Test func tagWithNoPrayersYieldsNone() async throws {
        try await withDatabase { database in
            try TagStore(database: database).seedSystemTags(now: .now)
            #expect(try TagStore(database: database).recentlyNotifiedTagId() != nil)
            #expect(NotificationTapHandler.recentlyNotifiedPrayers(database: database).isEmpty)
        }
    }

    @Test func taggedPrayersAreReturned() async throws {
        try await withDatabase { database in
            let tags = TagStore(database: database)
            try tags.seedSystemTags(now: .now)
            let tagId = try #require(try tags.recentlyNotifiedTagId())
            let store = PrayerStore(database: database)
            let a = try store.create(PrayerDraft(prayerCardId: 2, title: "tapA", tagIds: [tagId]), now: .now)
            let b = try store.create(PrayerDraft(prayerCardId: 2, title: "tapB", tagIds: [tagId]), now: .now)
            _ = try store.create(PrayerDraft(prayerCardId: 2, title: "tapUntagged", tagIds: []), now: .now)
            let ids = NotificationTapHandler.recentlyNotifiedPrayers(database: database).map(\.record.id)
            #expect(Set(ids) == [a, b])
            let expected = try store
                .prayers(segment: .active, tagIds: [tagId], isSessionUnlocked: false, includingArchivedCards: false)
                .map(\.record.id)
            #expect(ids == expected)
        }
    }

    @Test func `A tagged prayer on an archived card is not offered`() async throws {
        try await withDatabase { database in
            let tags = TagStore(database: database)
            try tags.seedSystemTags(now: .now)
            let tagId = try #require(try tags.recentlyNotifiedTagId())
            _ = try PrayerStore(database: database)
                .create(PrayerDraft(prayerCardId: 2, title: "tapArchived", tagIds: [tagId]), now: .now)
            try database.dbQueue.write { db in
                try db.execute(sql: """
                    UPDATE PrayerCard SET BoxId = (SELECT Id FROM CardBox WHERE SystemKey = 'archived') WHERE Id = 2
                    """)
            }
            #expect(NotificationTapHandler.recentlyNotifiedPrayers(database: database).isEmpty)
        }
    }

    @Test func nextClearsTagAfterPrayedWrite() async throws {
        try await withDatabase { database in
            let tags = TagStore(database: database)
            try tags.seedSystemTags(now: .now)
            let tagId = try #require(try tags.recentlyNotifiedTagId())
            let store = PrayerStore(database: database)
            let a = try store.create(PrayerDraft(prayerCardId: 2, title: "clearA", tagIds: [tagId]), now: .now)
            // On a second card, so one Next leaves it behind.
            let preferences = AppPreferences(
                defaults: UserDefaults(suiteName: "NotificationTapHandlerTests-\(UUID().uuidString)")!)
            let other = try CardMutations(database: database, preferences: preferences)
                .create(CardDraft(title: "clearOther"), now: .now)
            let b = try store.create(PrayerDraft(prayerCardId: other.id, title: "clearB", tagIds: [tagId]), now: .now)
            let items = NotificationTapHandler.recentlyNotifiedPrayers(database: database)
                .filter { [a, b].contains($0.record.id) }
            let session = try #require(try PrayerSession(items: items, database: database))
            let first = items[0].record.id
            let second = items[1].record.id
            session.next()
            try #expect(database.interactionCount(prayerId: first) == 1)
            try #expect(notifiedTagCount(database, prayerId: first) == 0)
            try #expect(notifiedTagCount(database, prayerId: second) == 1)
        }
    }
}
