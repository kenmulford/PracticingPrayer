import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private let testPreferences = AppPreferences(defaults: UserDefaults(suiteName: "PrayerEditorModelTests") ?? .standard)

@MainActor
private func withEditor(_ body: (PrayerDatabase) async throws -> Void) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("PrayerEditorModelTests-\(UUID().uuidString).db")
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

private struct ReconcileFailure: Error {}

@MainActor
private func newEditor(
    _ database: PrayerDatabase, prayerId: Int64? = nil, reminders: RecordingReconciler
) -> PrayerEditorModel {
    let model = PrayerEditorModel(prayerId: prayerId, cardId: prayerId == nil ? 2 : nil, cardTitle: "Card",
        database: database, preferences: testPreferences, reminders: reminders)
    model.load()
    return model
}

private func allPrayers(_ database: PrayerDatabase) throws -> [PrayerListItem] {
    try PrayerStore(database: database).prayers(segment: .all, isSessionUnlocked: true, includingArchivedCards: true)
}

private func daysAgo(_ days: Int) throws -> Date {
    try #require(Calendar.current.date(byAdding: .day, value: -days, to: Calendar.current.startOfDay(for: .now)))
}

@MainActor
@Suite struct PrayerEditorModelTests {
    @Test func newWithoutCardCannotSave() async throws {
        try await withEditor { database in
            let model = PrayerEditorModel(prayerId: nil, cardId: nil, cardTitle: nil,
                database: database, preferences: testPreferences, reminders: RecordingReconciler())
            model.load()
            model.title = "newWithoutCardCannotSave"
            #expect(model.isNew)
            #expect(!model.canSave)
        }
    }

    @Test func preselectedCardIsNotDirty() async throws {
        try await withEditor { database in
            let model = PrayerEditorModel(prayerId: nil, cardId: 2, cardTitle: "Card",
                database: database, preferences: testPreferences, reminders: RecordingReconciler())
            model.load()
            #expect(!model.isDirty)
            model.title = "x"
            #expect(model.isDirty)
            #expect(model.canSave)
        }
    }

    @Test func createAnsweredStoresDateOnly() async throws {
        try await withEditor { database in
            let tag = try TagStore(database: database).createTag(name: "createAnswered", color: "#336699", now: .now)
            let model = PrayerEditorModel(prayerId: nil, cardId: 2, cardTitle: "Card",
                database: database, preferences: testPreferences, reminders: RecordingReconciler())
            model.load()
            let yesterday = Calendar.current.date(byAdding: .hour, value: 15, to: Calendar.current.date(
                byAdding: .day, value: -1, to: Calendar.current.startOfDay(for: .now))!)!
            model.title = "createAnsweredStoresDateOnly"
            model.isAnswered = true
            model.answeredOn = yesterday
            model.tagIds = [tag.id]
            #expect(await model.save())
            let item = try PrayerStore(database: database).prayers(cardId: 2)
                .first { $0.record.title == "createAnsweredStoresDateOnly" }
            #expect(item?.record.isAnswered == true)
            #expect(item?.record.answeredAtTicks == Calendar.current.startOfDay(for: yesterday).ticks)
            #expect(item?.tagIds == [tag.id])
        }
    }

    @Test func saveAndAddAnotherKeepsCard() async throws {
        try await withEditor { database in
            let model = PrayerEditorModel(prayerId: nil, cardId: 2, cardTitle: "Card",
                database: database, preferences: testPreferences, reminders: RecordingReconciler())
            model.load()
            model.title = "saveAndAddAnotherKeepsCard"
            model.details = "notes"
            model.isAnswered = true
            #expect(await model.saveAndAddAnother())
            #expect(model.cardId == 2)
            #expect(model.title == "")
            #expect(model.details == "")
            #expect(model.tagIds.isEmpty)
            #expect(!model.isAnswered)
            let created = try PrayerStore(database: database).prayers(cardId: 2)
                .filter { $0.record.title == "saveAndAddAnotherKeepsCard" }
            #expect(created.count == 1)
        }
    }

    @Test func editLoadsThenMarksActive() async throws {
        try await withEditor { database in
            let tag = try TagStore(database: database).createTag(name: "editLoads", color: "#336699", now: .now)
            let store = PrayerStore(database: database)
            let id = try store.create(
                PrayerDraft(prayerCardId: 2, title: "editLoadsThenMarksActive", tagIds: [tag.id]), now: .now)
            try store.markAnswered(id: id, now: .now)
            let model = PrayerEditorModel(prayerId: id, cardId: nil, cardTitle: nil,
                database: database, preferences: testPreferences, reminders: RecordingReconciler())
            model.load()
            #expect(model.title == "editLoadsThenMarksActive")
            #expect(model.tagIds == [tag.id])
            #expect(model.isAnswered)
            #expect(!model.isDirty)
            model.isAnswered = false
            #expect(await model.save())
            let record = try store.prayers(cardId: 2).first { $0.record.id == id }?.record
            #expect(record?.isAnswered == false)
            #expect(record?.answeredAtTicks == nil)
        }
    }

    @Test func failedSaveKeepsEntries() async throws {
        try await withEditor { database in
            let model = PrayerEditorModel(prayerId: nil, cardId: 999_999, cardTitle: "Gone",
                database: database, preferences: testPreferences, reminders: RecordingReconciler())
            model.load()
            model.title = "failedSaveKeepsEntries"
            #expect(!(await model.save()))
            #expect(model.alert != nil)
            #expect(model.title == "failedSaveKeepsEntries")
        }
    }

    @Test func `A retry stores every current value`() async throws {
        try await withEditor { database in
            let tags = TagStore(database: database)
            let first = try tags.createTag(name: "retryFirst", color: "#336699", now: .now)
            let second = try tags.createTag(name: "retrySecond", color: "#993366", now: .now)
            let before = try allPrayers(database).count
            let reconciler = RecordingReconciler()
            reconciler.error = ReconcileFailure()
            let model = newEditor(database, reminders: reconciler)
            model.title = "retryOld"
            model.details = "old"
            model.tagIds = [first.id]
            model.remindMe = true
            model.frequency = .daily
            #expect(!(await model.save()))

            model.selectCard(id: 3, title: "Fixture Card 2")
            model.title = "retryNew"
            model.details = "new"
            model.tagIds = [second.id]
            model.frequency = .weekly
            model.dayOfWeek = 3
            model.reminderTime = try #require(
                Calendar.current.date(bySettingHour: 6, minute: 45, second: 0, of: .now))
            reconciler.error = nil
            #expect(await model.save())

            let items = try allPrayers(database)
            #expect(items.count == before + 1)
            let item = try #require(items.first { $0.record.title == "retryNew" })
            #expect(item.record.prayerCardId == 3)
            #expect(item.record.details == "new")
            #expect(item.tagIds == [second.id])
            #expect(item.record.canNotify)
            #expect(item.record.prayerFrequency == .weekly)
            #expect(item.record.notifyDayOfWeek == 3)
            #expect(item.record.notifyHour == 6)
            #expect(item.record.notifyMinute == 45)
        }
    }

    @Test func `A retry stores Answered turned on, and then its new date`() async throws {
        try await withEditor { database in
            let reconciler = RecordingReconciler()
            reconciler.error = ReconcileFailure()
            let model = newEditor(database, reminders: reconciler)
            model.title = "retryAnsweredDate"
            #expect(!(await model.save()))

            model.isAnswered = true
            model.answeredOn = try daysAgo(3)
            #expect(!(await model.save()))
            var record = try #require(allPrayers(database).first { $0.record.title == "retryAnsweredDate" }).record
            #expect(record.isAnswered)
            #expect(record.answeredAtTicks == (try daysAgo(3)).ticks)

            model.answeredOn = try daysAgo(1)
            reconciler.error = nil
            #expect(await model.save())
            record = try #require(allPrayers(database).first { $0.record.title == "retryAnsweredDate" }).record
            #expect(record.isAnswered)
            #expect(record.answeredAtTicks == (try daysAgo(1)).ticks)
        }
    }

    @Test(arguments: [false, true])
    func `A retry with Answered off makes the prayer active`(isExisting: Bool) async throws {
        try await withEditor { database in
            let title = "retryAnsweredOff"
            let existing = isExisting
                ? try PrayerStore(database: database).create(PrayerDraft(prayerCardId: 2, title: title), now: .now)
                : nil
            let reconciler = RecordingReconciler()
            reconciler.error = ReconcileFailure()
            let model = newEditor(database, prayerId: existing, reminders: reconciler)
            model.title = title
            model.isAnswered = true
            #expect(!(await model.save()))

            model.isAnswered = false
            reconciler.error = nil
            #expect(await model.save())
            let record = try #require(allPrayers(database).first { $0.record.title == title }).record
            #expect(!record.isAnswered)
            #expect(record.answeredAtTicks == nil)
        }
    }

    @Test func `A retry stores cleared details, tags and reminder`() async throws {
        try await withEditor { database in
            let tag = try TagStore(database: database).createTag(name: "retryCleared", color: "#336699", now: .now)
            let reconciler = RecordingReconciler()
            reconciler.error = ReconcileFailure()
            let model = newEditor(database, reminders: reconciler)
            model.title = "retryCleared"
            model.details = "notes"
            model.tagIds = [tag.id]
            model.remindMe = true
            model.reminderDate = try daysAgo(-1)
            #expect(!(await model.save()))

            model.details = ""
            model.tagIds = []
            model.remindMe = false
            reconciler.error = nil
            #expect(await model.save())
            let item = try #require(allPrayers(database).first { $0.record.title == "retryCleared" })
            #expect(item.record.details == nil)
            #expect(item.tagIds.isEmpty)
            #expect(!item.record.canNotify)
        }
    }

    @Test func `Repeated failed saves leave one prayer`() async throws {
        try await withEditor { database in
            let before = try allPrayers(database).count
            let reconciler = RecordingReconciler()
            reconciler.error = ReconcileFailure()
            let model = newEditor(database, reminders: reconciler)
            for title in ["repeatedOne", "repeatedTwo", "repeatedThree"] {
                model.alert = nil
                model.title = title
                #expect(!(await model.save()))
                #expect(model.alert != nil)
                #expect(model.title == title)
            }
            let items = try allPrayers(database)
            #expect(items.count == before + 1)
            #expect(items.contains { $0.record.title == "repeatedThree" })
        }
    }

    @Test func `A title emptied after a failed save leaves the prayer unchanged`() async throws {
        try await withEditor { database in
            let reconciler = RecordingReconciler()
            reconciler.error = ReconcileFailure()
            let model = newEditor(database, reminders: reconciler)
            model.title = "emptiedTitle"
            #expect(!(await model.save()))
            let created = try #require(allPrayers(database).first { $0.record.title == "emptiedTitle" })

            model.title = "  "
            reconciler.error = nil
            #expect(!model.canSave)
            #expect(!(await model.save()))
            #expect(!(await model.saveAndAddAnother()))
            #expect(try allPrayers(database).first { $0.record.id == created.record.id } == created)
        }
    }

    @Test(arguments: [false, true])
    func `Save and Add Another after a failure updates the created prayer`(failedOnAddAnother: Bool) async throws {
        try await withEditor { database in
            let before = try allPrayers(database).count
            let reconciler = RecordingReconciler()
            reconciler.error = ReconcileFailure()
            let model = newEditor(database, reminders: reconciler)
            model.title = "addAnotherOld"
            model.isAnswered = true
            if failedOnAddAnother {
                #expect(!(await model.saveAndAddAnother()))
            } else {
                #expect(!(await model.save()))
            }

            model.title = "addAnotherNew"
            reconciler.error = nil
            #expect(await model.saveAndAddAnother())
            #expect(try allPrayers(database).count == before + 1)
            #expect(model.title == "")
            #expect(!model.isAnswered)
            #expect(model.cardId == 2)

            model.title = "addAnotherNext"
            #expect(await model.save())
            let items = try allPrayers(database)
            #expect(items.count == before + 2)
            #expect(items.first { $0.record.title == "addAnotherNew" }?.record.isAnswered == true)
            #expect(items.first { $0.record.title == "addAnotherNext" }?.record.isAnswered == false)
        }
    }

    @Test func deleteRemovesPrayer() async throws {
        try await withEditor { database in
            let store = PrayerStore(database: database)
            let id = try store.create(PrayerDraft(prayerCardId: 2, title: "deleteRemovesPrayer"), now: .now)
            let reconciler = RecordingReconciler()
            let model = PrayerEditorModel(prayerId: id, cardId: nil, cardTitle: nil,
                database: database, preferences: testPreferences, reminders: reconciler)
            model.load()
            #expect(await model.delete())
            #expect(reconciler.count == 1)
            #expect(try store.prayers(cardId: 2).first { $0.record.id == id } == nil)
        }
    }

    @Test func `Deleting a prayer from the editor announces it`() async throws {
        try await withEditor { database in
            let id = try PrayerStore(database: database)
                .create(PrayerDraft(prayerCardId: 2, title: "announcedDelete"), now: .now)
            let announced = RecordedAnnouncements()
            let model = PrayerEditorModel(prayerId: id, cardId: nil, cardTitle: nil,
                database: database, preferences: testPreferences, reminders: RecordingReconciler(),
                announce: announced.record)
            model.load()
            #expect(await model.delete())
            #expect(announced.messages == ["Prayer deleted"])
        }
    }
}
