import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withDatabase(
    archivedFolderId: Int = 0,
    _ body: (PrayerDatabase, AppPreferences) async throws -> Void
) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("CardRowActionModelTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: "CardRowActionModelTests-\(UUID().uuidString)")!)
    preferences.archivedFolderId = archivedFolderId
    try await body(database, preferences)
}

private func model(
    favorite: Bool = false, archived: Bool = false, system: Bool = false, masked: Bool = false, count: Int = 0
) -> CardRowActionModel {
    CardRowActionModel(
        title: "Card", isFavorite: favorite, isArchived: archived, isSystem: system, isMasked: masked,
        activePrayerCount: count)
}

@MainActor
@Suite struct CardRowActionModelTests {
    @Test func activeCardActions() {
        let m = model(count: 1)
        #expect(m.menuActions == [.pray, .edit, .favorite, .moveTo, .archive, .delete])
        #expect(m.leadingActions == [.favorite])
        #expect(m.trailingActions == [.archive, .delete])
    }

    @Test func favoritedArchivedCardActions() {
        let m = model(favorite: true, archived: true, count: 1)
        #expect(m.menuActions == [.pray, .edit, .unfavorite, .moveTo, .unarchive, .delete])
        #expect(m.leadingActions == [.unfavorite])
        #expect(m.trailingActions == [.unarchive, .delete])
    }

    @Test func `A card with no active prayers leaves Pray out of its menu`() {
        #expect(model(count: 0).menuActions == [.edit, .favorite, .moveTo, .archive, .delete])
    }

    @Test func `Only the menu's delete item ends in an ellipsis`() {
        #expect(String(localized: CardRowAction.delete.menuTitle) == "Delete…")
        #expect(String(localized: CardRowAction.delete.title) == "Delete")
        #expect(String(localized: CardRowAction.moveTo.menuTitle) == "Move To…")
        #expect(String(localized: CardRowAction.edit.menuTitle) == "Edit")
    }

    @Test func `Pray is the only card action with the praying hands`() {
        #expect(CardRowAction.allCases.filter { $0.icon == .prayingHands } == [.pray])
    }

    @Test(arguments: [(0, [CardRowAction.moveTo]), (2, [.pray, .moveTo])])
    func `The Quick Add card offers Move To, and Pray with an active prayer, and no swipe action`(
        count: Int, menu: [CardRowAction]
    ) {
        let m = model(system: true, count: count)
        #expect(m.menuActions == menu)
        #expect(m.leadingActions.isEmpty && m.trailingActions.isEmpty)
    }

    @Test(arguments: [false, true])
    func `A masked card has no actions`(system: Bool) {
        let m = model(system: system, masked: true, count: 1)
        #expect(m.menuActions.isEmpty && m.leadingActions.isEmpty && m.trailingActions.isEmpty)
    }

    @Test func deleteMessageCounts() {
        #expect(model(count: 0).deleteMessage == "Delete “Card”?")
        #expect(model(count: 1).deleteMessage == "Delete “Card” and its 1 prayer?")
        #expect(model(count: 2).deleteMessage == "Delete “Card” and its 2 prayers?")
    }

    @Test func performFavoritePersists() async throws {
        try await withDatabase { database, preferences in
            #expect(CardRowActionModel.perform(.favorite, cardId: 2, database: database, preferences: preferences, isSessionUnlocked: false, reconcile: {}) == nil)
            let fresh = CardDetailModel(cardId: 2, database: database, preferences: preferences)
            fresh.load()
            #expect(fresh.card?.isFavorite == true)
        }
    }

    @Test func archiveThenUnarchiveRestoresBox() async throws {
        try await withDatabase(archivedFolderId: 2) { database, preferences in
            _ = CardRowActionModel.perform(.archive, cardId: 2, database: database, preferences: preferences, isSessionUnlocked: false, reconcile: {})
            let archived = CardDetailModel(cardId: 2, database: database, preferences: preferences)
            archived.load()
            #expect(archived.card?.boxId == 2)
            _ = CardRowActionModel.perform(.unarchive, cardId: 2, database: database, preferences: preferences, isSessionUnlocked: false, reconcile: {})
            let restored = CardDetailModel(cardId: 2, database: database, preferences: preferences)
            restored.load()
            #expect(restored.isArchived == false)
            #expect(restored.collectionName == "Loose Cards")
        }
    }

    @Test func `A row change that would lower protection asks, and leaves the card without the check`() async throws {
        try await withDatabase(archivedFolderId: 2) { database, preferences in
            let locked = try makeCollection("Row Locked", .lockedVisible, in: database)
            @MainActor func stored() -> Int64? {
                let m = CardDetailModel(
                    cardId: 2, database: database, preferences: preferences, isSessionUnlocked: true)
                m.load()
                return m.card?.boxId
            }
            @MainActor func asks(_ action: CardRowAction) -> Bool {
                CardRowActionModel.requiresOwnerVerification(
                    action, cardId: 2, database: database, preferences: preferences)
            }
            @MainActor func move(toBox boxId: Int64, ownerVerified: Bool = false) -> String? {
                CardRowActionModel.move(
                    cardId: 2, toBox: boxId, database: database, preferences: preferences, isSessionUnlocked: false,
                    ownerVerified: ownerVerified, reconcile: {})
            }
            #expect(move(toBox: locked) == nil)

            #expect(CardRowActionModel.moveRequiresOwnerVerification(
                cardId: 2, toBox: 0, database: database, preferences: preferences))
            #expect(asks(.archive))
            for action in CardRowAction.allCases where action != .archive {
                #expect(!asks(action))
            }

            #expect(move(toBox: 0) != nil)
            #expect(CardRowActionModel.perform(
                .archive, cardId: 2, database: database, preferences: preferences, isSessionUnlocked: false,
                reconcile: {}) != nil)
            #expect(stored() == locked)

            #expect(CardRowActionModel.perform(
                .archive, cardId: 2, database: database, preferences: preferences, isSessionUnlocked: false,
                ownerVerified: true, reconcile: {}) == nil)
            #expect(stored() == 2)
            // Going back into the Locked collection raises protection.
            #expect(!asks(.unarchive))
        }
    }

    private func perform(
        _ action: CardRowAction, in harness: ReminderHarness, ownerVerified: Bool = false, reconcile: () -> Void
    ) -> String? {
        CardRowActionModel.perform(
            action, cardId: 2, database: harness.database, preferences: harness.preferences,
            isSessionUnlocked: false, ownerVerified: ownerVerified, reconcile: reconcile)
    }

    private func move(toBox boxId: Int64, in harness: ReminderHarness, reconcile: () -> Void) -> String? {
        CardRowActionModel.move(
            cardId: 2, toBox: boxId, database: harness.database, preferences: harness.preferences,
            isSessionUnlocked: false, reconcile: reconcile)
    }

    @Test func `A row's Move To, Archive and Unarchive rebuild the reminders`() async throws {
        try await withReminders { harness in
            let locked = try makeCollection("Row Reminder", .lockedVisible, in: harness.database)

            let moves = try await harness.rebuilds { reconcile in
                let error = move(toBox: locked, in: harness, reconcile: reconcile)
                #expect(error == nil)
            }
            #expect(moves == 1)
            #expect(harness.pendingBodies == [ReminderScheduler.protectedBody])

            let archives = try await harness.rebuilds { reconcile in
                let error = perform(.archive, in: harness, ownerVerified: true, reconcile: reconcile)
                #expect(error == nil)
            }
            #expect(archives == 1)
            #expect(harness.pendingBodies == ["Fixture Prayer 1"])

            let unarchives = try await harness.rebuilds { reconcile in
                let error = perform(.unarchive, in: harness, reconcile: reconcile)
                #expect(error == nil)
            }
            #expect(unarchives == 1)
            #expect(harness.pendingBodies == [ReminderScheduler.protectedBody])
        }
    }

    @Test func `A favorite, or a refused or failed row change, starts no rebuild`() async throws {
        try await withReminders { harness in
            _ = try await harness.protectCard()

            let count = try await harness.rebuilds { reconcile in
                let favorite = perform(.favorite, in: harness, reconcile: reconcile)
                let unfavorite = perform(.unfavorite, in: harness, reconcile: reconcile)
                let moved = move(toBox: 0, in: harness, reconcile: reconcile)
                let archived = perform(.archive, in: harness, reconcile: reconcile)
                #expect(favorite == nil && unfavorite == nil)
                #expect(moved != nil && archived != nil)
            }
            try harness.mutations.archive(id: 2, now: .now, ownerVerified: true)
            try harness.failWrites()
            let failed = try await harness.rebuilds { reconcile in
                let unarchived = perform(.unarchive, in: harness, ownerVerified: true, reconcile: reconcile)
                #expect(unarchived != nil)
            }

            #expect(count == 0)
            #expect(failed == 0)
        }
    }

    @Test func `A row's Delete rebuilds the reminders, and a failed one does not`() async throws {
        try await withReminders { harness in
            let failed = try await harness.rebuilds { reconcile in
                let error = CardRowActionModel.perform(
                    .delete, cardId: 999_999, database: harness.database, preferences: harness.preferences,
                    isSessionUnlocked: false, reconcile: reconcile)
                #expect(error != nil)
            }
            #expect(failed == 0)

            let deletes = try await harness.rebuilds { reconcile in
                let error = perform(.delete, in: harness, reconcile: reconcile)
                #expect(error == nil)
            }
            #expect(deletes == 1)
            #expect(harness.pendingBodies == [])
        }
    }

    @Test func `Each row action announces its result once`() async throws {
        try await withDatabase(archivedFolderId: 2) { database, preferences in
            let box = try CollectionStore(database: database).create(name: "Row Announced", now: .now)
            let announcements = RecordedAnnouncements()
            @MainActor func perform(_ action: CardRowAction) -> String? {
                CardRowActionModel.perform(
                    action, cardId: 2, database: database, preferences: preferences, isSessionUnlocked: false,
                    announce: announcements.record, reconcile: {})
            }
            @MainActor func move(_ cardId: Int64, toBox boxId: Int64) -> String? {
                CardRowActionModel.move(
                    cardId: cardId, toBox: boxId, database: database, preferences: preferences,
                    isSessionUnlocked: false, announce: announcements.record, reconcile: {})
            }
            #expect(perform(.favorite) == nil)
            #expect(perform(.unfavorite) == nil)
            #expect(move(2, toBox: box.id) == nil)
            #expect(move(2, toBox: 0) == nil)
            #expect(perform(.archive) == nil)
            #expect(perform(.unarchive) == nil)
            #expect(perform(.delete) == nil)
            // Card 4 is the Quick Add card.
            #expect(move(4, toBox: box.id) == nil)
            #expect(announcements.messages == [
                "Card favorited", "Card unfavorited", "Moved 1 card to Row Announced",
                "Moved 1 card to Loose Cards", "Archived 1 card", "Unarchived 1 card", "Deleted 1 card",
                "Moved 1 card to Row Announced",
            ])
        }
    }

    @Test func `A card with no prayers announces the same strings`() async throws {
        try await withDatabase { database, preferences in
            let made = try CardMutations(database: database, preferences: preferences).create(
                CardDraft(title: "Empty", boxId: 0, protectionMode: .unprotected), now: .now)
            let announcements = RecordedAnnouncements()
            #expect(CardRowActionModel.perform(
                .delete, cardId: made.id, database: database, preferences: preferences, isSessionUnlocked: false,
                announce: announcements.record, reconcile: {}) == nil)
            #expect(announcements.messages == ["Deleted 1 card"])
        }
    }

    @Test func `A refused or failed row action announces nothing`() async throws {
        let announcements = RecordedAnnouncements()
        try await withReminders { harness in
            _ = try await harness.protectCard()
            @MainActor func perform(
                _ action: CardRowAction, cardId: Int64 = 2, ownerVerified: Bool = false
            ) -> String? {
                CardRowActionModel.perform(
                    action, cardId: cardId, database: harness.database, preferences: harness.preferences,
                    isSessionUnlocked: false, ownerVerified: ownerVerified, announce: announcements.record,
                    reconcile: {})
            }
            @MainActor func move(ownerVerified: Bool = false) -> String? {
                CardRowActionModel.move(
                    cardId: 2, toBox: 0, database: harness.database, preferences: harness.preferences,
                    isSessionUnlocked: false, ownerVerified: ownerVerified, announce: announcements.record,
                    reconcile: {})
            }
            #expect(move() != nil)
            #expect(perform(.archive) != nil)

            try harness.mutations.archive(id: 2, now: .now, ownerVerified: true)
            try harness.failWrites()
            #expect(perform(.favorite) != nil)
            #expect(move(ownerVerified: true) != nil)
            #expect(perform(.unarchive, ownerVerified: true) != nil)
            #expect(perform(.delete, cardId: 999_999) != nil)

            #expect(announcements.messages.isEmpty)
        }
    }

    @Test func performFailureReturnsMessage() async throws {
        try await withDatabase { database, preferences in
            #expect(CardRowActionModel.perform(.delete, cardId: 999_999, database: database, preferences: preferences, isSessionUnlocked: false, reconcile: {}) != nil)
        }
    }

    @Test func previewTitlesAreActiveOnly() async throws {
        try await withDatabase { database, preferences in
            #expect(CardRowActionModel.previewTitles(cardId: 2, database: database, preferences: preferences, isSessionUnlocked: false).count == 1)
        }
    }

    @Test func hiddenCardActionsNeedTheLiveUnlockState() async throws {
        try await withDatabase { database, preferences in
            let made = try CardMutations(database: database, preferences: preferences).create(
                CardDraft(title: "Secret", boxId: 0, protectionMode: .hidden), now: .now)
            @MainActor func isFavorite() -> Bool? {
                let m = CardDetailModel(
                    cardId: made.id, database: database, preferences: preferences, isSessionUnlocked: true)
                m.load()
                return m.card?.isFavorite
            }
            _ = CardRowActionModel.perform(
                .favorite, cardId: made.id, database: database, preferences: preferences, isSessionUnlocked: false,
                reconcile: {})
            #expect(isFavorite() == false)
            #expect(CardRowActionModel.perform(
                .favorite, cardId: made.id, database: database, preferences: preferences, isSessionUnlocked: true,
                reconcile: {}) == nil)
            #expect(isFavorite() == true)
        }
    }
}
