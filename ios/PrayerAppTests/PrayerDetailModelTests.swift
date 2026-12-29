import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withModel(
    title: String, tagNames: [String] = [], interactions: Int = 0,
    announce: @escaping @MainActor (String) -> Void = { _ in },
    _ body: (PrayerDetailModel, PrayerDatabase, Int64, RecordingReconciler) async throws -> Void
) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("PrayerDetailModelTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    var tagIds: [Int64] = []
    for name in tagNames {
        tagIds.append(try TagStore(database: database).createTag(name: name, color: "#336699", now: .now).id)
    }
    let store = PrayerStore(database: database)
    let id = try store.create(PrayerDraft(prayerCardId: 2, title: title, tagIds: tagIds), now: .now)
    for _ in 0..<interactions {
        try PrayerInteractionRecorder(database: database).recordPrayed(prayerIds: [id], now: .now)
    }
    let reconciler = RecordingReconciler()
    let model = PrayerDetailModel(prayerId: id, database: database, reminders: reconciler, announce: announce)
    model.load()
    try await body(model, database, id, reconciler)
}

/// The summaries of reminders set for 9:00, worded for one locale.
@MainActor
private struct ReminderWording {
    let locale: Locale
    let calendar: Calendar
    let march5: Date
    let time: String

    init(_ identifier: String) {
        let locale = Locale(identifier: identifier)
        var calendar = Calendar(identifier: .gregorian)
        calendar.locale = locale
        let march5 = calendar.date(from: DateComponents(year: 2027, month: 3, day: 5)) ?? .now
        time = (calendar.date(bySettingHour: 9, minute: 0, second: 0, of: march5) ?? march5)
            .formatted(Date.FormatStyle(date: .omitted, time: .shortened, locale: locale, calendar: calendar, timeZone: calendar.timeZone))
        self.locale = locale
        self.calendar = calendar
        self.march5 = march5
    }

    func summary(
        _ frequency: PrayerFrequency, canNotify: Bool = true, dayOfWeek: Int? = nil, dayOfMonth: Int? = nil,
        dateTicks: Int64? = nil
    ) -> String {
        let record = PrayerRequestRecord(
            id: 1, prayerCardId: 1, title: "t", details: nil, canNotify: canNotify, prayerFrequency: frequency,
            isAnswered: false, answeredAtTicks: nil, notifyHour: 9, notifyMinute: 0,
            notifyDayOfWeek: dayOfWeek, notifyDayOfMonth: dayOfMonth, notifyDateTicks: dateTicks,
            isImported: nil, createdAtTicks: 0, updatedAtTicks: 0)
        return PrayerDetailModel.reminderSummary(record, calendar: calendar, locale: locale)
    }
}

@MainActor
@Suite struct PrayerDetailModelTests {
    @Test func reloadAfterRelockHidesProtectedPrayer() async throws {
        try await withModel(title: "reloadAfterRelockHidesProtectedPrayer") { _, database, _, reconciler in
            let card = try CardMutations(database: database, preferences: AppPreferences(defaults: UserDefaults(suiteName: "PrayerDetailModelTests-\(UUID().uuidString)")!))
                .create(CardDraft(title: "Hidden reloadAfterRelock", protectionMode: .hidden), now: .now)
            let id = try PrayerStore(database: database)
                .create(PrayerDraft(prayerCardId: card.id, title: "secret"), now: .now)
            var unlocked = true
            let model = PrayerDetailModel(
                prayerId: id, database: database, reminders: reconciler, isSessionUnlocked: { unlocked })
            model.load()
            #expect(model.phase == .loaded)
            unlocked = false
            model.load()
            #expect(model.phase == .notFound)
            #expect(model.prayer == nil)
        }
    }

    @Test func loadShowsPrayer() async throws {
        try await withModel(title: "loadShowsPrayer") { model, database, _, _ in
            let cardTitle = try database.cardList(isSessionUnlocked: false).sections
                .flatMap(\.cards).first { $0.card.id == 2 }?.card.title
            #expect(model.phase == .loaded)
            #expect(model.prayer?.title == "loadShowsPrayer")
            #expect(model.cardTitle == cardTitle)
        }
    }

    @Test func missingIdIsNotFound() async throws {
        try await withModel(title: "missingIdIsNotFound") { _, database, _, _ in
            let model = PrayerDetailModel(prayerId: 999_999, database: database, reminders: RecordingReconciler())
            model.load()
            #expect(model.phase == .notFound)
            #expect(model.prayer == nil)
        }
    }

    @Test func prayedSummaryHiddenAtZero() async throws {
        try await withModel(title: "prayedSummaryHiddenAtZero") { model, _, _, _ in
            #expect(model.prayedSummary == nil)
        }
    }

    @Test func prayedSummarySingular() async throws {
        try await withModel(title: "prayedSummarySingular", interactions: 1) { model, _, _, _ in
            #expect(model.prayedSummary?.hasPrefix("1 time since ") == true)
        }
    }

    @Test func prayedSummaryPlural() async throws {
        try await withModel(title: "prayedSummaryPlural", interactions: 3) { model, _, _, _ in
            #expect(model.prayedSummary?.hasPrefix("3 times since ") == true)
        }
    }

    @Test func markAnsweredStampsToday() async throws {
        try await withModel(title: "markAnsweredStampsToday") { model, _, _, _ in
            let now = Date.now
            await model.markAnswered(now: now)
            #expect(model.prayer?.isAnswered == true)
            #expect(model.prayer?.answeredAtTicks == Calendar.current.startOfDay(for: now).ticks)
        }
    }

    @Test func markActiveClearsAnswered() async throws {
        try await withModel(title: "markActiveClearsAnswered") { model, _, _, _ in
            await model.markAnswered()
            await model.markActive()
            #expect(model.prayer?.answeredAtTicks == nil)
            #expect(model.prayer?.isAnswered == false)
        }
    }

    @Test func markAnsweredReconciles() async throws {
        try await withModel(title: "markAnsweredReconciles") { model, _, _, reconciler in
            await model.markAnswered()
            #expect(reconciler.count == 1)
        }
    }

    @Test(arguments: [("en_US", "Mar 5", "Mar 5, 2027"), ("en_GB", "5 Mar", "5 Mar 2027")])
    func reminderSummaryWordings(identifier: String, monthDay: String, fullDate: String) {
        let wording = ReminderWording(identifier)
        let time = wording.time
        let march5 = wording.march5.ticks

        #expect(wording.summary(.weekly, canNotify: false) == "Off")
        #expect(wording.summary(.weekly, dayOfWeek: 0) == "Weekly on Sunday at \(time)")
        #expect(wording.summary(.daily) == "Daily at \(time)")
        #expect(wording.summary(.monthly, dayOfMonth: 3) == "Monthly on the 3rd at \(time)")
        #expect(wording.summary(.yearly, dateTicks: march5) == "Yearly on \(monthDay) at \(time)")
        #expect(wording.summary(.oneTime, dateTicks: march5) == "Once on \(fullDate) at \(time)")
    }

    @Test(arguments: ["en_US", "en_GB"], [nil, -1, 7] as [Int?])
    func `A weekly reminder without a real weekday names only its time`(identifier: String, weekday: Int?) {
        let wording = ReminderWording(identifier)
        #expect(wording.summary(.weekly, dayOfWeek: weekday) == "Weekly at \(wording.time)")
    }

    @Test(arguments: ["en_US", "en_GB"], [nil, -1, 0, 32] as [Int?])
    func `A monthly reminder without a real day names only its time`(identifier: String, day: Int?) {
        let wording = ReminderWording(identifier)
        #expect(wording.summary(.monthly, dayOfMonth: day) == "Monthly at \(wording.time)")
    }

    @Test func deleteRemovesPrayer() async throws {
        try await withModel(title: "deleteRemovesPrayer") { model, _, _, reconciler in
            #expect(await model.delete())
            #expect(reconciler.count == 1)
            model.load()
            #expect(model.phase == .notFound)
        }
    }

    @Test func mutationOnMissingPrayerSetsError() async throws {
        try await withModel(title: "mutationOnMissingPrayerSetsError") { model, database, id, _ in
            try PrayerStore(database: database).delete(id: id)
            await model.markAnswered()
            #expect(model.errorMessage != nil)
            #expect(!model.isMutating)
        }
    }

    @Test func `Each action on a prayer's page announces its result once`() async throws {
        let announcements = RecordedAnnouncements()
        try await withModel(title: "announces", announce: announcements.record) { model, _, _, _ in
            await model.markAnswered()
            await model.markActive()
            #expect(await model.delete())
            #expect(announcements.messages == [
                "Prayer marked as answered", "Prayer marked as active", "Prayer deleted",
            ])
        }
    }

    @Test func `A failed write on a prayer's page announces nothing`() async throws {
        let announcements = RecordedAnnouncements()
        try await withModel(title: "failedWrite", announce: announcements.record) { model, database, id, _ in
            try PrayerStore(database: database).delete(id: id)
            await model.markAnswered()
            #expect(model.errorMessage != nil)
            model.errorMessage = nil
            await model.markActive()
            #expect(model.errorMessage != nil)
            model.errorMessage = nil
            #expect(await model.delete() == false)
            #expect(model.errorMessage != nil)
            #expect(announcements.messages.isEmpty)
        }
    }

    @Test func `A failed reminder rebuild announces nothing`() async throws {
        struct RebuildFailure: Error {}
        let announcements = RecordedAnnouncements()
        try await withModel(title: "failedRebuild", announce: announcements.record) { model, _, _, reconciler in
            reconciler.error = RebuildFailure()
            await model.markAnswered()
            await model.markActive()
            #expect(await model.delete() == false)
            #expect(reconciler.count == 3)
            #expect(announcements.messages.isEmpty)
        }
    }

    @Test func tagsLoadForPrayer() async throws {
        try await withModel(title: "tagsLoadForPrayer", tagNames: ["tagsLoadForPrayer"]) { model, _, _, _ in
            #expect(model.tags.map(\.name) == ["tagsLoadForPrayer"])
        }
    }

    @Test func tagTextContrast() {
        #expect(PrayerDetailModel.prefersDarkText(onTagHex: "#FFFF00"))
        #expect(!PrayerDetailModel.prefersDarkText(onTagHex: "#000080"))
        #expect(PrayerDetailModel.prefersDarkText(onTagHex: "#F0CE54"))
    }

    @Test(arguments: UserColorStore.defaultPaletteHexValues)
    func `A preset tag color takes white text`(hex: String) {
        #expect(!PrayerDetailModel.prefersDarkText(onTagHex: hex))
    }
}
