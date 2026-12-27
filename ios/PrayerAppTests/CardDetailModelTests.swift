import Foundation
import PrayerKit
import SQLite3
import SwiftUI
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withModel(
    cardId: Int64 = 2, archivedFolderId: Int = 0, sql: String? = nil,
    announce: @escaping @MainActor (String) -> Void = { _ in },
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
    // For rows no store API can write.
    if let sql {
        var handle: OpaquePointer?
        try #require(sqlite3_open(copy.path, &handle) == SQLITE_OK)
        defer { sqlite3_close(handle) }
        try #require(sqlite3_exec(handle, sql, nil, nil, nil) == SQLITE_OK)
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: "CardDetailModelTests-\(UUID().uuidString)")!)
    preferences.archivedFolderId = archivedFolderId
    let model = CardDetailModel(
        cardId: cardId, database: database, preferences: preferences, announce: announce)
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
            #expect(
                CardRowActionsHost<EmptyView>.moveTargets(database, isSessionUnlocked: false).map(\.name)
                    == ["Alpha", "Zeta"])
            model.move(toBox: alpha.id, reconcile: {})
            #expect(model.collectionName == "Alpha")
        }
    }

    @Test func `A session change keeps the search`() async throws {
        try await withModel { model, _ in
            model.searchText = "zzz"
            model.load()

            model.setSessionUnlocked(true)
            #expect(model.searchText == "zzz")
            #expect(model.activePrayers.isEmpty)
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
            try mutations.move(id: card.id, toBox: box.id, now: .now, ownerVerified: false)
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

    @Test(arguments: [false, true])
    func `An open page keeps a card's real name once it is Locked`(movesToCollection: Bool) async throws {
        try await withModel { model, database in
            let card = try #require(model.card)
            if movesToCollection {
                model.move(toBox: try makeCollection("Detail Locks", .lockedVisible, in: database), reconcile: {})
            } else {
                try CardMutations(database: database, preferences: AppPreferences(
                    defaults: UserDefaults(suiteName: "CardDetailModelTests-\(UUID().uuidString)")!)
                ).update(
                    id: card.id, with: CardDraft(title: card.title, boxId: 0, protectionMode: .lockedVisible),
                    now: .now, ownerVerified: false)
                model.load()
            }

            #expect(model.card?.title == card.title)
            #expect(!model.canShowShare)
            #expect(model.errorMessage == nil)

            let fresh = CardDetailModel(
                cardId: card.id, database: database, preferences: AppPreferences(
                    defaults: UserDefaults(suiteName: "CardDetailModelTests-\(UUID().uuidString)")!))
            fresh.load()
            #expect(fresh.card?.title == ProtectionPolicy.maskedTitle)
        }
    }

    @Test func `An open page that cannot read its card keeps what it shows`() async throws {
        try await withModel { model, database in
            let title = try #require(model.card?.title)
            try database.close()

            model.load()

            #expect(model.card?.title == title)
            #expect(model.errorMessage != nil)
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
            model.move(toBox: box.id, reconcile: {})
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
        }
    }

    @Test func archiveThenUnarchive() async throws {
        try await withModel(archivedFolderId: 2) { model, _ in
            #expect(model.archive(reconcile: {}))
            #expect(model.isArchived)
            model.unarchive(reconcile: {})
            #expect(!model.isArchived)
        }
    }

    @Test func failedArchiveKeepsCard() async throws {
        try await withModel(archivedFolderId: 0) { model, _ in
            let before = model.card?.boxId
            #expect(!model.archive(reconcile: {}))
            #expect(model.errorMessage != nil)
            #expect(model.card?.boxId == before)
        }
    }

    @Test(arguments: [false, true])
    func `A lowering Move To and Archive ask, and leave the card without the check`(
        isSessionUnlocked: Bool
    ) async throws {
        try await withModel(archivedFolderId: 2) { model, database in
            let locked = try makeCollection("Detail Lowering", .lockedVisible, in: database)
            #expect(!model.moveRequiresOwnerVerification(toBox: locked))
            model.move(toBox: locked, reconcile: {})
            model.setSessionUnlocked(isSessionUnlocked)
            #expect(model.moveRequiresOwnerVerification(toBox: 0))
            #expect(!model.moveRequiresOwnerVerification(toBox: locked))
            #expect(model.archiveRequiresOwnerVerification)
            #expect(!model.unarchiveRequiresOwnerVerification)

            model.move(toBox: 0, reconcile: {})
            #expect(model.errorMessage != nil)
            #expect(!model.archive(reconcile: {}))
            model.load()
            #expect(model.card?.boxId == locked)

            model.errorMessage = nil
            model.move(toBox: 0, ownerVerified: true, reconcile: {})
            #expect(model.card?.boxId == 0)
            model.move(toBox: locked, reconcile: {})
            #expect(model.archive(ownerVerified: true, reconcile: {}))
            #expect(model.isArchived)
            #expect(model.errorMessage == nil)
        }
    }

    @Test func `A lowering Unarchive asks, and leaves the card without the check`() async throws {
        // SQL, because no store call protects the Archived collection.
        let protectedArchive = "UPDATE CardBox SET ProtectAllCards = 1, CardProtectionMode = 1 WHERE Id = 2; "
            + "UPDATE PrayerCard SET BoxId = 2, PreArchiveBoxId = NULL WHERE Id = 2"
        try await withModel(archivedFolderId: 2, sql: protectedArchive) { model, _ in
            model.setSessionUnlocked(true)
            #expect(model.unarchiveRequiresOwnerVerification)
            model.unarchive(reconcile: {})
            #expect(model.errorMessage != nil)
            #expect(model.isArchived)

            model.errorMessage = nil
            model.unarchive(ownerVerified: true, reconcile: {})
            #expect(model.card?.boxId == 0)
        }
    }

    @Test func `A change the write would refuse asks for no check`() async throws {
        try await withModel { model, database in
            model.move(toBox: try makeCollection("Detail Refused", .lockedVisible, in: database), reconcile: {})
            #expect(!model.moveRequiresOwnerVerification(toBox: 999))
            // No Archived folder is set here.
            #expect(!model.archiveRequiresOwnerVerification)
        }
    }

    private func page(in harness: ReminderHarness) -> CardDetailModel {
        let model = CardDetailModel(cardId: 2, database: harness.database, preferences: harness.preferences)
        model.load()
        return model
    }

    @Test func `Move To, Archive and Unarchive rebuild the reminders`() async throws {
        try await withReminders { harness in
            let locked = try makeCollection("Detail Reminder", .lockedVisible, in: harness.database)
            let model = page(in: harness)

            let moves = try await harness.rebuilds { model.move(toBox: locked, reconcile: $0) }
            #expect(moves == 1)
            #expect(harness.pendingBodies == [ReminderScheduler.protectedBody])

            let archives = try await harness.rebuilds { model.archive(ownerVerified: true, reconcile: $0) }
            #expect(archives == 1)
            #expect(harness.pendingBodies == ["Fixture Prayer 1"])

            let unarchives = try await harness.rebuilds { model.unarchive(reconcile: $0) }
            #expect(unarchives == 1)
            #expect(harness.pendingBodies == [ReminderScheduler.protectedBody])
        }
    }

    @Test func `A refused or failed Move To, Archive or Unarchive starts no rebuild`() async throws {
        try await withReminders { harness in
            _ = try await harness.protectCard()
            let model = page(in: harness)

            let refused = try await harness.rebuilds { reconcile in
                model.move(toBox: 0, reconcile: reconcile)
                model.archive(reconcile: reconcile)
            }
            try harness.mutations.archive(id: 2, now: .now, ownerVerified: true)
            try harness.failWrites()
            let failed = try await harness.rebuilds { reconcile in
                model.move(toBox: 0, ownerVerified: true, reconcile: reconcile)
                model.unarchive(ownerVerified: true, reconcile: reconcile)
            }

            #expect(refused == 0)
            #expect(failed == 0)
        }
    }

    @Test func `Each card action announces its result once`() async throws {
        let announcements = RecordedAnnouncements()
        try await withModel(archivedFolderId: 2, announce: announcements.record) { model, database in
            let box = try CollectionStore(database: database).create(name: "Detail Announced", now: .now)
            model.toggleFavorite()
            model.toggleFavorite()
            model.move(toBox: box.id, reconcile: {})
            model.move(toBox: box.id, reconcile: {})
            model.move(toBox: 0, reconcile: {})
            model.archive(reconcile: {})
            model.unarchive(reconcile: {})
            #expect(model.delete())
            #expect(announcements.messages == [
                "Card favorited", "Card unfavorited", "Moved 1 card to Detail Announced",
                "Moved 1 card to Detail Announced", "Moved 1 card to Loose Cards", "Archived 1 card",
                "Unarchived 1 card", "Deleted 1 card",
            ])
        }
    }

    @Test func `A refused or failed card action announces nothing`() async throws {
        let announcements = RecordedAnnouncements()
        try await withReminders { harness in
            _ = try await harness.protectCard()
            let model = CardDetailModel(
                cardId: 2, database: harness.database, preferences: harness.preferences,
                announce: announcements.record)
            model.load()
            model.move(toBox: 0, reconcile: {})
            #expect(!model.archive(reconcile: {}))
            #expect(model.errorMessage != nil)

            try harness.mutations.archive(id: 2, now: .now, ownerVerified: true)
            try harness.failWrites()
            model.load()
            model.errorMessage = nil
            model.toggleFavorite()
            #expect(model.errorMessage != nil)
            model.errorMessage = nil
            model.move(toBox: 0, ownerVerified: true, reconcile: {})
            #expect(model.errorMessage != nil)
            model.errorMessage = nil
            model.unarchive(ownerVerified: true, reconcile: {})
            #expect(model.errorMessage != nil)

            let missing = CardDetailModel(
                cardId: 999_999, database: harness.database, preferences: harness.preferences,
                announce: announcements.record)
            #expect(!missing.delete())

            #expect(announcements.messages.isEmpty)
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

    @Test func `Each prayer action on a card announces its result once`() async throws {
        let announcements = RecordedAnnouncements()
        try await withModel(announce: announcements.record) { model, _ in
            let id = try #require(model.activePrayers.first?.id)
            model.markAnswered(prayerId: id)
            model.markActive(prayerId: id)
            model.deletePrayer(id: id)
            #expect(announcements.messages == [
                "Prayer marked as answered", "Prayer marked as active", "Prayer deleted",
            ])
        }
    }

    @Test func `A failed prayer action on a card announces nothing`() async throws {
        let announcements = RecordedAnnouncements()
        try await withModel(announce: announcements.record) { model, database in
            let id = try #require(model.activePrayers.first?.id)
            try PrayerStore(database: database).delete(id: id)
            model.markAnswered(prayerId: id)
            #expect(model.errorMessage != nil)
            model.errorMessage = nil
            model.markActive(prayerId: id)
            #expect(model.errorMessage != nil)
            model.errorMessage = nil
            model.deletePrayer(id: id)
            #expect(model.errorMessage != nil)
            #expect(announcements.messages.isEmpty)
        }
    }

    @Test func systemCardFlag() async throws {
        try await withModel(cardId: 4) { model, _ in
            #expect(model.isSystem)
        }
    }

    @Test(arguments: [
        (CardProtectionMode.unprotected, true), (.lockedVisible, false), (.hidden, false),
    ])
    func `Only an unprotected card offers Share`(mode: CardProtectionMode, canShare: Bool) async throws {
        try await withModel { model, database in
            let card = try #require(model.card)
            try CardMutations(database: database, preferences: AppPreferences(
                defaults: UserDefaults(suiteName: "CardDetailModelTests-\(UUID().uuidString)")!)
            ).update(
                id: card.id, with: CardDraft(title: card.title, boxId: 0, protectionMode: mode),
                now: .now, ownerVerified: true)
            model.setSessionUnlocked(true)
            model.load()
            #expect(model.canShowShare == canShare)
        }
    }

    @Test func `The Quick Add card offers no Share`() async throws {
        try await withModel(cardId: 4) { model, _ in
            #expect(model.card != nil)
            #expect(!model.canShowShare)
        }
    }

    @Test func `A prayed card reports its last prayed date`() async throws {
        try await withModel { model, _ in
            let prayed = try Date(ticks: 638_712_864_000_000_000)
            #expect(model.lastPrayed == prayed)
        }
    }

    @Test func `A card never prayed has no last prayed date`() async throws {
        try await withModel(cardId: 1) { model, _ in
            #expect(model.card != nil)
            #expect(model.lastPrayed == nil)
            #expect(model.errorMessage == nil)
        }
    }

    @Test func `A reload picks up a new last prayed date`() async throws {
        try await withModel(cardId: 1) { model, database in
            let prayer = try #require(model.activePrayers.first)
            let now = Date(timeIntervalSince1970: 1_800_000_000)
            try PrayerInteractionRecorder(database: database).recordPrayed(prayerIds: [prayer.id], now: now)
            model.load()
            #expect(model.lastPrayed == now)
        }
    }

    @Test func `A failed read of the last prayed date is reported`() async throws {
        let unreadable = "INSERT INTO PrayerInteraction (PrayerId, InteractionType, InteractionAt, CreatedAt, UpdatedAt) "
            + "VALUES (5, 'Prayed', 'unreadable', 1, 1)"
        try await withModel(sql: unreadable) { model, _ in
            #expect(model.card != nil)
            #expect(model.errorMessage != nil)
        }
    }

    @Test(arguments: [
        (CardProtectionMode.unprotected, false), (.lockedVisible, false), (.hidden, true),
    ])
    func `Only a Hidden card takes the Hidden mark`(mode: CardProtectionMode, isMarked: Bool) async throws {
        try await withModel { model, database in
            let card = try #require(model.card)
            try CardMutations(database: database, preferences: AppPreferences(
                defaults: UserDefaults(suiteName: "CardDetailModelTests-\(UUID().uuidString)")!)
            ).update(
                id: card.id, with: CardDraft(title: card.title, boxId: 0, protectionMode: mode),
                now: .now, ownerVerified: true)
            model.setSessionUnlocked(true)
            model.load()
            #expect(model.isHiddenCard == isMarked)
        }
    }

    @Test func `A card in a Hidden collection takes the Hidden mark once unlocked`() async throws {
        try await withModel { model, database in
            let store = CollectionStore(database: database)
            let box = try store.create(name: "Detail Marked", now: .now)
            model.move(toBox: box.id, reconcile: {})
            try store.setProtection(
                id: box.id, protectAllCards: true, mode: .hidden, now: .now, ownerVerified: true)
            model.setSessionUnlocked(true)
            #expect(model.isHiddenCard)
            #expect(model.collectionName == "Detail Marked")
        }
    }
}
