import Foundation
import GRDB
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
    try await body(QuickAddModel(database: database, preselectsSystemCard: true), database)
}

// long-upgraded.db holds one card with the quick_add key, as Id 4 titled "Quick Add".
private func execute(_ sql: String, in database: PrayerDatabase) async throws {
    try await database.dbQueue.write { try $0.execute(sql: sql) }
}

private func prayerTitles(onSystemCardIn database: PrayerDatabase) async throws -> [String] {
    try await database.dbQueue.read {
        try String.fetchAll(
            $0,
            sql: "SELECT r.Title FROM PrayerRequest r JOIN PrayerCard c ON c.Id = r.PrayerCardId "
                + "WHERE c.SystemKey = 'quick_add' ORDER BY r.Id")
    }
}

@MainActor
@Suite struct QuickAddModelTests {
    @Test func canSaveNeedsTitleAndTarget() async throws {
        try await withModel { model in
            #expect(!model.canSave)
            model.addTo = .newCard
            model.prayers[0].title = "Healing"
            #expect(!model.canSave)
            model.cardTitle = "Family"
            #expect(model.canSave)
            model.addTo = .existingCard
            #expect(model.canSave)
            model.selectCard(id: 1, title: "Card")
            #expect(model.canSave)
            model.prayers[0].title = "  "
            #expect(!model.canSave)
        }
    }

    @Test func switchingModeKeepsPrayersAndClearsOtherTarget() async throws {
        try await withModel { model in
            model.prayers[0].title = "Healing"
            model.addTo = .newCard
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

    @Test func `Collections leave out Hidden and mark Locked while locked`() async throws {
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

    @Test func `A selected collection that turns Hidden is kept and saved into`() async throws {
        try await withModelAndDatabase { model, database in
            let hidden = try makeCollection("Quick Kept", .hidden, in: database)
            model.addTo = .newCard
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
            model.addTo = .newCard
            model.prayers[0].title = "Healing"
            model.cardTitle = "Family"
            let saved = await model.save()
            #expect(saved)
            #expect(model.errorMessage == nil)
        }
    }

    @Test func `Opens on the Quick Add card and a prayer title alone saves onto it`() async throws {
        try await withModelAndDatabase { model, database in
            #expect(model.addTo == .existingCard)
            model.loadSystemCard()
            #expect(model.selectedCardId == 4)
            #expect(model.selectedCardTitle == "Quick Add")
            #expect(!model.canSave)
            model.prayers[0].title = "Healing"
            #expect(model.canSave)
            #expect(await model.save())
            let titles = try await prayerTitles(onSystemCardIn: database)
            #expect(titles.last == "Healing")
        }
    }

    @Test(arguments: [
        "DELETE FROM PrayerCard WHERE SystemKey = 'quick_add'",
        "UPDATE PrayerCard SET SystemKey = NULL WHERE SystemKey = 'quick_add'",
    ])
    func `Without a keyed card nothing is written until Save creates one`(setup: String) async throws {
        try await withModelAndDatabase { model, database in
            try await execute(setup, in: database)
            let before = try await database.dbQueue.read { $0.totalChangesCount }
            model.loadCollections()
            model.loadSystemCard()
            #expect(model.selectedCardId == nil)
            #expect(model.selectedCardTitle == "Quick Add")
            let after = try await database.dbQueue.read { $0.totalChangesCount }
            #expect(after == before)

            model.prayers[0].title = "Healing"
            #expect(model.canSave)
            #expect(await model.save())
            let titles = try await prayerTitles(onSystemCardIn: database)
            #expect(titles == ["Healing"])
        }
    }

    @Test func `Only a different card counts as a change`() async throws {
        try await withModel { model in
            model.loadSystemCard()
            #expect(!model.isDirty)
            model.addTo = .newCard
            #expect(!model.isDirty)
            model.addTo = .existingCard
            #expect(!model.isDirty)
            model.selectCard(id: 4, title: "Quick Add")
            #expect(!model.isDirty)
            model.selectCard(id: 1, title: "Card")
            #expect(model.isDirty)
        }
    }

    @Test func `Switching back from New Card preselects the Quick Add card again`() async throws {
        try await withModel { model in
            model.loadSystemCard()
            model.selectCard(id: 1, title: "Card")
            model.addTo = .newCard
            model.addTo = .existingCard
            #expect(model.selectedCardId == 4)
            #expect(model.selectedCardTitle == "Quick Add")
            #expect(!model.isDirty)
        }
    }

    @Test(arguments: [CardProtectionMode.lockedVisible, .hidden])
    func `A protected Quick Add card is masked while locked and still saves`(mode: CardProtectionMode) async throws {
        try await withModelAndDatabase { model, database in
            try await execute(
                "UPDATE PrayerCard SET Title = 'Private', ProtectionMode = \(mode.rawValue) WHERE Id = 4",
                in: database)
            model.loadSystemCard(isSessionUnlocked: false)
            #expect(model.selectedCardId == 4)
            #expect(model.selectedCardTitle == ProtectionPolicy.maskedTitle)
            model.loadSystemCard(isSessionUnlocked: true)
            #expect(model.selectedCardTitle == "Private")

            model.selectCard(id: 4, title: "Private")
            model.loadSystemCard(isSessionUnlocked: false)
            #expect(model.selectedCardTitle == ProtectionPolicy.maskedTitle)

            model.prayers[0].title = "Healing"
            #expect(await model.save())
            let titles = try await prayerTitles(onSystemCardIn: database)
            #expect(titles.last == "Healing")
        }
    }

    @Test func `Reading the Quick Add card again keeps a different picked card`() async throws {
        try await withModel { model in
            model.loadSystemCard()
            model.selectCard(id: 1, title: "Card")
            model.loadSystemCard(isSessionUnlocked: true)
            #expect(model.selectedCardId == 1)
            #expect(model.selectedCardTitle == "Card")
        }
    }

    @Test(arguments: [CardProtectionMode.lockedVisible, .hidden])
    func `A lock clears a protected pick and an unlock does not bring it back`(mode: CardProtectionMode) async throws {
        try await withModelAndDatabase { model, database in
            try await execute("UPDATE PrayerCard SET ProtectionMode = \(mode.rawValue) WHERE Id = 1", in: database)
            model.loadSystemCard(isSessionUnlocked: true)
            model.prayers[0].title = "Healing"
            model.selectCard(id: 1, title: "General")

            model.loadSystemCard(isSessionUnlocked: false)
            model.clearProtectedPick()
            #expect(model.selectedCardId == 4)
            #expect(model.selectedCardTitle == "Quick Add")
            #expect(model.prayers[0].title == "Healing")
            #expect(model.cardErrorMessage == nil)

            model.loadSystemCard(isSessionUnlocked: true)
            #expect(model.selectedCardId == 4)
        }
    }

    @Test func `A lock keeps an unprotected pick`() async throws {
        try await withModel { model in
            model.loadSystemCard()
            model.selectCard(id: 1, title: "General")
            model.clearProtectedPick()
            #expect(model.selectedCardId == 1)
            #expect(model.selectedCardTitle == "General")
        }
    }

    @Test(arguments: [false, true])
    func `A lock keeps a protected Quick Add card`(isPickedByHand: Bool) async throws {
        try await withModelAndDatabase { model, database in
            try await execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 4", in: database)
            model.loadSystemCard(isSessionUnlocked: true)
            if isPickedByHand { model.selectCard(id: 4, title: "Quick Add") }

            model.loadSystemCard(isSessionUnlocked: false)
            model.clearProtectedPick()
            #expect(model.selectedCardId == 4)
            #expect(model.selectedCardTitle == ProtectionPolicy.maskedTitle)
            model.prayers[0].title = "Healing"
            #expect(model.canSave)
        }
    }

    @Test func `A picked card that can't be read at the lock is cleared`() async throws {
        try await withModelAndDatabase { model, database in
            model.selectCard(id: 1, title: "General")
            try await execute("ALTER TABLE PrayerCard RENAME TO Unreadable", in: database)
            model.clearProtectedPick()
            #expect(model.selectedCardId == nil)
            #expect(model.selectedCardTitle != "General")
            #expect(model.cardErrorMessage != nil)
        }
    }

    @Test func `A failed read or save keeps the Quick Add preselection`() async throws {
        try await withModelAndDatabase { model, database in
            try await execute("UPDATE PrayerCard SET Title = 'Private' WHERE Id = 4", in: database)
            model.loadSystemCard(isSessionUnlocked: true)
            #expect(model.selectedCardTitle == "Private")
            #expect(model.cardErrorMessage == nil)

            try await execute("ALTER TABLE PrayerCard RENAME COLUMN SystemKey TO Unreadable", in: database)
            model.loadSystemCard(isSessionUnlocked: false)
            #expect(model.cardErrorMessage != nil)
            #expect(model.selectedCardTitle == "Quick Add")
            #expect(model.addTo == .existingCard)
            #expect(!model.isDirty)

            model.prayers[0].title = "Healing"
            #expect(model.canSave)
            #expect(await model.save() == false)
            #expect(model.errorMessage != nil)
            #expect(model.prayers[0].title == "Healing")
            #expect(model.selectedCardTitle == "Quick Add")
        }
    }
}
