import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withModel(_ body: (QuickAddModel) async throws -> Void) async throws {
    try await withModelAndDatabase { model, _ in try await body(model) }
}

@MainActor
private func withModelAndDatabase(_ body: (QuickAddModel, PrayerDatabase) async throws -> Void) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("QuickAddModelTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    try await body(QuickAddModel(database: database), database)
}

private func makeCollection(
    _ name: String, _ mode: CardProtectionMode, in database: PrayerDatabase
) throws -> Int64 {
    let store = CollectionStore(database: database)
    let box = try store.create(name: name, now: .now)
    if mode != .unprotected {
        try store.setProtection(id: box.id, protectAllCards: true, mode: mode, now: .now, ownerVerified: true)
    }
    return box.id
}

@MainActor
@Suite struct QuickAddModelTests {
    @Test func canSaveNeedsTitleAndTarget() async throws {
        try await withModel { model in
            #expect(!model.canSave)
            model.prayers[0].title = "Healing"
            #expect(!model.canSave)
            model.cardTitle = "Family"
            #expect(model.canSave)
            model.addTo = .existingCard
            #expect(!model.canSave)
            model.selectCard(id: 1, title: "Card")
            #expect(model.canSave)
            model.prayers[0].title = "  "
            #expect(!model.canSave)
        }
    }

    @Test func switchingModeKeepsPrayersAndClearsOtherTarget() async throws {
        try await withModel { model in
            model.prayers[0].title = "Healing"
            model.cardTitle = "Family"
            model.collectionId = 2
            model.addTo = .existingCard
            #expect(model.cardTitle.isEmpty)
            #expect(model.collectionId == 0)
            #expect(model.prayers[0].title == "Healing")
            model.selectCard(id: 1, title: "Card")
            model.addTo = .newCard
            #expect(model.selectedCardId == nil)
            #expect(model.selectedCardTitle == nil)
            #expect(model.prayers[0].title == "Healing")
        }
    }

    @Test func removePrayerKeepsLastEntry() async throws {
        try await withModel { model in
            let only = model.prayers[0].id
            model.removePrayer(id: only)
            #expect(model.prayers.count == 1)
            model.addPrayer()
            #expect(model.prayers.count == 2)
            model.removePrayer(id: only)
            #expect(model.prayers.count == 1)
            #expect(model.prayers[0].id != only)
        }
    }

    @Test func isDirtyTracksEntries() async throws {
        try await withModel { model in
            #expect(!model.isDirty)
            model.prayers[0].title = "Healing"
            #expect(model.isDirty)
            model.prayers[0].title = ""
            #expect(!model.isDirty)
            model.addPrayer()
            #expect(model.isDirty)
        }
    }

    @Test func collectionsExcludeSystem() async throws {
        try await withModel { model in
            model.loadCollections()
            #expect(!model.collections.contains { $0.box.isSystem })
        }
    }

    @Test func collectionsLeaveOutHiddenAndMarkLockedWhileLocked() async throws {
        try await withModelAndDatabase { model, database in
            let locked = try makeCollection("Quick Locked", .lockedVisible, in: database)
            let hidden = try makeCollection("Quick Hidden", .hidden, in: database)
            model.loadCollections(isSessionUnlocked: false)
            #expect(model.collections.first { $0.id == locked }?.isLocked == true)
            #expect(!model.collections.contains { $0.id == hidden })
            #expect(model.hiddenCollectionId == nil)

            model.loadCollections(isSessionUnlocked: true)
            #expect(model.collections.first { $0.id == locked }?.isLocked == false)
            #expect(model.collections.contains { $0.id == hidden })
        }
    }

    @Test func selectedCollectionThatTurnsHiddenIsKeptAndSavedInto() async throws {
        try await withModelAndDatabase { model, database in
            let hidden = try makeCollection("Quick Kept", .hidden, in: database)
            model.loadCollections(isSessionUnlocked: true)
            model.collectionId = hidden
            #expect(model.hiddenCollectionId == nil)

            model.loadCollections(isSessionUnlocked: false)
            #expect(model.collectionId == hidden)
            #expect(model.hiddenCollectionId == hidden)

            model.cardTitle = "Kept card"
            model.prayers[0].title = "Healing"
            #expect(await model.save())
            let section = try database.cardList(isSessionUnlocked: true).sections.first { $0.boxId == hidden }
            #expect(section?.cards.map(\.card.title) == ["Kept card"])
        }
    }

    @Test func failedSaveKeepsEntries() async throws {
        try await withModel { model in
            model.addTo = .existingCard
            model.prayers[0].title = "Healing"
            model.selectCard(id: 999, title: "X")
            let saved = await model.save()
            #expect(!saved)
            #expect(model.errorMessage != nil)
            #expect(model.prayers[0].title == "Healing")
            #expect(!model.isSaving)
        }
    }

    @Test func saveReturnsTrue() async throws {
        try await withModel { model in
            model.prayers[0].title = "Healing"
            model.cardTitle = "Family"
            let saved = await model.save()
            #expect(saved)
            #expect(model.errorMessage == nil)
        }
    }
}
