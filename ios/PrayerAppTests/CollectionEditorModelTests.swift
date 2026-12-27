import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withDatabase(_ body: (PrayerDatabase) async throws -> Void) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("CollectionEditorModelTests-\(UUID().uuidString).db")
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

private func hiddenCollection(_ store: CollectionStore, _ name: String) throws -> Int64 {
    let id = try store.create(name: name, now: .now).id
    try store.setProtection(id: id, protectAllCards: true, mode: .hidden, now: .now, ownerVerified: false)
    return id
}

@MainActor
@Suite struct CollectionEditorModelTests {
    @Test func canSaveNeedsTrimmedNameUpToFifty() async throws {
        try await withDatabase { database in
            let model = CollectionEditorModel(database: database, collection: nil)
            for name in ["", "   ", String(repeating: "a", count: 51)] {
                model.name = name
                #expect(!model.canSave)
            }
            model.name = " Ministry "
            #expect(model.canSave)
        }
    }

    @Test func isDirtyIgnoresModeWhileProtectionOff() async throws {
        try await withDatabase { database in
            let box = try CollectionStore(database: database).create(name: "Dirty Test", now: .now)
            let model = CollectionEditorModel(database: database, collection: box)
            #expect(!model.isDirty)
            model.protectionMode = .hidden
            #expect(!model.isDirty)
            model.protectAllCards = true
            #expect(model.isDirty)
        }
    }

    @Test func newEditorDefaults() async throws {
        try await withDatabase { database in
            let model = CollectionEditorModel(database: database, collection: nil)
            #expect(model.isNew)
            #expect(model.name.isEmpty)
            #expect(!model.protectAllCards)
            #expect(model.protectionMode == .lockedVisible)
        }
    }

    @Test func saveNewCreatesCollection() async throws {
        try await withDatabase { database in
            let model = CollectionEditorModel(database: database, collection: nil)
            model.name = " Ministry "
            #expect(model.save(reconcile: {}))
            let saved = try CollectionStore(database: database).collections().first { $0.name == "Ministry" }
            #expect(saved != nil)
            #expect(saved?.protectAllCards == false)
        }
    }

    @Test func saveDuplicateKeepsValuesAndSetsAlert() async throws {
        try await withDatabase { database in
            _ = try CollectionStore(database: database).create(name: "Family", now: .now)
            let model = CollectionEditorModel(database: database, collection: nil)
            model.name = "Family"
            #expect(!model.save(reconcile: {}))
            #expect(model.alert == .duplicateName("Family"))
            #expect(model.name == "Family")
        }
    }

    @Test(arguments: [false, true])
    func `Save while locked with a Hidden name sets no alert`(editing: Bool) async throws {
        try await withDatabase { database in
            let store = CollectionStore(database: database)
            let hidden = try hiddenCollection(store, "Family")
            let box = editing ? try store.create(name: "Home", now: .now) : nil
            let model = CollectionEditorModel(database: database, collection: box)
            model.name = "Family"
            #expect(model.save(reconcile: {}))
            #expect(model.alert == nil)
            let saved = try store.collections()
            #expect(saved.first { $0.id == hidden }?.name == "Family 2")
            #expect(saved.contains { $0.name == "Family" && $0.id != hidden })
        }
    }

    @Test func `Save while unlocked with a Hidden name sets the duplicate alert`() async throws {
        try await withDatabase { database in
            let store = CollectionStore(database: database)
            _ = try hiddenCollection(store, "Family")
            let before = try store.collections()
            let model = CollectionEditorModel(database: database, collection: nil)
            model.name = "Family"
            #expect(!model.save(isSessionUnlocked: true, reconcile: {}))
            #expect(model.alert == .duplicateName("Family"))
            #expect(try store.collections() == before)
        }
    }

    @Test func saveEditPersistsNameAndProtection() async throws {
        try await withDatabase { database in
            let store = CollectionStore(database: database)
            let box = try store.create(name: "Before", now: .now)
            let model = CollectionEditorModel(database: database, collection: box)
            model.name = "After"
            model.protectAllCards = true
            model.protectionMode = .hidden
            #expect(model.save(reconcile: {}))
            let saved = try store.collections().first { $0.id == box.id }
            #expect(saved?.name == "After")
            #expect(saved?.protectAllCards == true)
            #expect(saved?.cardProtectionMode == .hidden)
        }
    }

    @Test(arguments: [CardProtectionMode.lockedVisible, .hidden])
    func `A save that protects a collection's cards rebuilds their reminders`(mode: CardProtectionMode) async throws {
        try await withReminders { harness in
            let id = try makeCollection("Collection Reminder", .unprotected, in: harness.database)
            try harness.mutations.move(id: 2, toBox: id, now: .now, ownerVerified: false)
            let box = try #require(try CollectionStore(database: harness.database).collections().first { $0.id == id })
            let model = CollectionEditorModel(database: harness.database, collection: box)
            model.protectAllCards = true
            model.protectionMode = mode

            let count = try await harness.rebuilds { reconcile in
                let saved = model.save(reconcile: reconcile)
                #expect(saved)
            }

            #expect(count == 1)
            #expect(harness.pendingBodies == [ReminderScheduler.protectedBody])
        }
    }

    @Test func `A refused or failed collection save starts no rebuild`() async throws {
        try await withReminders { harness in
            let locked = try await harness.protectCard()
            let store = CollectionStore(database: harness.database)
            let box = try #require(try store.collections().first { $0.id == locked })
            let lowering = CollectionEditorModel(database: harness.database, collection: box)
            lowering.protectAllCards = false
            let duplicate = CollectionEditorModel(database: harness.database, collection: nil)
            duplicate.name = box.name

            let refused = try await harness.rebuilds { reconcile in
                let lowered = lowering.save(reconcile: reconcile)
                let created = duplicate.save(isSessionUnlocked: true, reconcile: reconcile)
                #expect(!lowered && !created)
            }
            try harness.failWrites()
            let failed = try await harness.rebuilds { reconcile in
                let saved = lowering.save(ownerVerified: true, reconcile: reconcile)
                #expect(!saved)
            }

            #expect(refused == 0)
            #expect(failed == 0)
        }
    }

    @Test func deleteUnassignRemovesCollection() async throws {
        try await withDatabase { database in
            let store = CollectionStore(database: database)
            let box = try store.create(name: "Doomed", now: .now)
            let model = CollectionEditorModel(database: database, collection: box)
            #expect(model.delete(option: .unassignCards))
            #expect(try store.collections().allSatisfy { $0.id != box.id })
        }
    }
}
