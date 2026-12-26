import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withModel(
    cardId: Int64 = 2, archivedFolderId: Int = 0,
    _ body: (CardDetailModel, PrayerDatabase) async throws -> Void
) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("CardDetailModelTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: "CardDetailModelTests-\(UUID().uuidString)")!)
    preferences.archivedFolderId = archivedFolderId
    let model = CardDetailModel(cardId: cardId, database: database, preferences: preferences)
    model.load()
    try await body(model, database)
}

@MainActor
@Suite struct CardDetailModelTests {
    @Test func loadSplitsSections() async throws {
        try await withModel { model, _ in
            #expect(model.activePrayers.count == 1)
            #expect(model.answeredPrayers.count == 1)
            #expect(model.collectionName == "Loose Cards")
        }
    }

    @Test func canPrayIgnoresSearch() async throws {
        try await withModel { model, _ in
            model.searchText = "zzz"
            model.load()
            #expect(model.canPray)
        }
    }

    @Test func searchScopesToCard() async throws {
        try await withModel { model, _ in
            model.searchText = "zzz"
            model.load()
            #expect(model.activePrayers.isEmpty)
            #expect(model.answeredPrayers.isEmpty)
        }
    }

    @Test func toggleFavoriteFlips() async throws {
        try await withModel { model, _ in
            #expect(model.card?.isFavorite == false)
            model.toggleFavorite()
            #expect(model.card?.isFavorite == true)
        }
    }

    @Test func moveTargetsAreUserCollectionsAToZ() async throws {
        try await withModel { model, database in
            let store = CollectionStore(database: database)
            _ = try store.create(name: "Zeta", now: .now)
            let alpha = try store.create(name: "Alpha", now: .now)
            model.load()
            #expect(model.moveTargets.map(\.name) == ["Alpha", "Zeta"])
            model.move(toBox: alpha.id)
            #expect(model.collectionName == "Alpha")
        }
    }

    @Test func `Move targets follow the session and keep the search`() async throws {
        try await withModel { model, database in
            let store = CollectionStore(database: database)
            let locked = try store.create(name: "Detail Locked", now: .now)
            try store.setProtection(
                id: locked.id, protectAllCards: true, mode: .lockedVisible, now: .now, ownerVerified: true)
            let hidden = try store.create(name: "Detail Hidden", now: .now)
            try store.setProtection(
                id: hidden.id, protectAllCards: true, mode: .hidden, now: .now, ownerVerified: true)
            model.searchText = "zzz"
            model.load()
            #expect(model.moveTargets.first { $0.id == locked.id }?.isLocked == true)
            #expect(!model.moveTargets.contains { $0.id == hidden.id })

            model.setSessionUnlocked(true)
            #expect(model.moveTargets.first { $0.id == locked.id }?.isLocked == false)
            #expect(model.moveTargets.contains { $0.id == hidden.id })
            #expect(model.searchText == "zzz")
        }
    }

    // Stale fields would put the old title back on the next save from this page.
    @Test func `An open page still reloads its card once the collection is Hidden`() async throws {
        try await withModel { model, database in
            let store = CollectionStore(database: database)
            let box = try store.create(name: "Detail Reloads", now: .now)
            let mutations = CardMutations(database: database, preferences: AppPreferences(
                defaults: UserDefaults(suiteName: "CardDetailModelTests-\(UUID().uuidString)")!))
            let card = try #require(model.card)
            try mutations.move(id: card.id, toBox: box.id, now: .now)
            try store.setProtection(
                id: box.id, protectAllCards: true, mode: .hidden, now: .now, ownerVerified: true)
            model.load()

            try mutations.update(
                id: card.id,
                with: CardDraft(
                    title: "Renamed while hidden", boxId: box.id,
                    protectionMode: card.protectionMode ?? .unprotected),
                now: .now, ownerVerified: false)
            model.load()
            #expect(model.card?.title == "Renamed while hidden")
            #expect(model.card?.boxId == box.id)
            #expect(model.collectionName == "")
        }
    }

    @Test func `A loaded card that is deleted elsewhere is reported deleted`() async throws {
        try await withModel { model, database in
            #expect(!model.isCardDeleted)
            try CardMutations(database: database, preferences: AppPreferences(
                defaults: UserDefaults(suiteName: "CardDetailModelTests-\(UUID().uuidString)")!)
            ).delete(id: model.cardId)
            model.load()
            #expect(model.isCardDeleted)
        }
    }

    @Test func `A new page loads nothing for a card in a Hidden collection`() async throws {
        try await withModel { model, database in
            let store = CollectionStore(database: database)
            let box = try store.create(name: "Detail New Page", now: .now)
            let card = try #require(model.card)
            model.move(toBox: box.id)
            try store.setProtection(
                id: box.id, protectAllCards: true, mode: .hidden, now: .now, ownerVerified: true)
            let fresh = CardDetailModel(
                cardId: card.id, database: database, preferences: AppPreferences(
                    defaults: UserDefaults(suiteName: "CardDetailModelTests-\(UUID().uuidString)")!))
            fresh.load()
            #expect(fresh.card == nil)
            #expect(fresh.collectionName == "")
        }
    }

    // The second argument is the card's own setting: with its own Locked setting the card stays in the locked
    // list, and with none the list leaves it out.
    @Test(arguments: [CardProtectionMode.unprotected, .lockedVisible])
    func `A collection that turns Hidden loses its name`(cardMode: CardProtectionMode) async throws {
        try await withModel { model, database in
            let store = CollectionStore(database: database)
            let box = try store.create(name: "Detail Turns Hidden", now: .now)
            let card = try #require(model.card)
            try CardMutations(database: database, preferences: AppPreferences(
                defaults: UserDefaults(suiteName: "CardDetailModelTests-\(UUID().uuidString)")!)
            ).update(
                id: card.id, with: CardDraft(title: card.title, boxId: box.id, protectionMode: cardMode),
                now: .now, ownerVerified: true)
            model.load()
            #expect(model.collectionName == "Detail Turns Hidden")

            try store.setProtection(
                id: box.id, protectAllCards: true, mode: .hidden, now: .now, ownerVerified: true)
            model.load()
            #expect(model.collectionName == "")
            #expect(!model.moveTargets.contains { $0.id == box.id })
        }
    }

    @Test func archiveThenUnarchive() async throws {
        try await withModel(archivedFolderId: 2) { model, _ in
            #expect(model.archive())
            #expect(model.isArchived)
            model.unarchive()
            #expect(!model.isArchived)
        }
    }

    @Test func failedArchiveKeepsCard() async throws {
        try await withModel(archivedFolderId: 0) { model, _ in
            let before = model.card?.boxId
            #expect(!model.archive())
            #expect(model.errorMessage != nil)
            #expect(model.card?.boxId == before)
        }
    }

    @Test func deleteRemovesCardAndPrayers() async throws {
        try await withModel { model, database in
            #expect(model.prayerCount == 2)
            #expect(model.delete())
            let remaining = try PrayerStore(database: database).prayers(cardId: 2)
            #expect(remaining.isEmpty)
        }
    }

    @Test func markAnsweredMovesPrayer() async throws {
        try await withModel { model, _ in
            let id = try #require(model.activePrayers.first?.id)
            model.markAnswered(prayerId: id)
            #expect(model.activePrayers.isEmpty)
            #expect(model.answeredPrayers.contains { $0.id == id })
        }
    }

    @Test func systemCardFlag() async throws {
        try await withModel(cardId: 4) { model, _ in
            #expect(model.isSystem)
        }
    }
}
